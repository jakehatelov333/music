package cn.edu.seig.vibemusic.playhistory;

import cn.edu.seig.vibemusic.config.CorsConfig;
import cn.edu.seig.vibemusic.config.RolePathPermissionsConfig;
import cn.edu.seig.vibemusic.config.RolePermissionManager;
import cn.edu.seig.vibemusic.config.WebConfig;
import cn.edu.seig.vibemusic.constant.JwtClaimsConstant;
import cn.edu.seig.vibemusic.controller.ListeningStatisticsController;
import cn.edu.seig.vibemusic.handler.GlobalExceptionHandler;
import cn.edu.seig.vibemusic.interceptor.LoginInterceptor;
import cn.edu.seig.vibemusic.interceptor.RateLimitInterceptor;
import cn.edu.seig.vibemusic.model.vo.ListeningStatisticsVO;
import cn.edu.seig.vibemusic.security.AuthSessionService;
import cn.edu.seig.vibemusic.security.CurrentUser;
import cn.edu.seig.vibemusic.security.RedisRateLimiter;
import cn.edu.seig.vibemusic.service.ListeningStatisticsService;
import cn.edu.seig.vibemusic.util.ThreadLocalUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Actual controller plus production interceptor chain, with external services replaced. */
class ListeningStatisticsEndpointTest {
    @Configuration @EnableWebMvc
    @Import({WebConfig.class, CorsConfig.class, LoginInterceptor.class,
            ListeningStatisticsController.class, GlobalExceptionHandler.class})
    static class Config {
        @Bean ObjectMapper mapper() { return new ObjectMapper().findAndRegisterModules(); }
        @Bean AuthSessionService sessions() { return mock(AuthSessionService.class); }
        @Bean ListeningStatisticsService statistics() { return mock(ListeningStatisticsService.class); }
        @Bean RolePermissionManager permissions() {
            var paths = new RolePathPermissionsConfig();
            paths.setPermissions(Map.of("ROLE_USER", List.of("/play-history/"), "ROLE_ADMIN", List.of("/admin/")));
            return new RolePermissionManager(paths);
        }
        @Bean RateLimitInterceptor limits(ObjectMapper mapper) {
            return new RateLimitInterceptor(mock(RedisRateLimiter.class), mapper);
        }
    }

    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;
    private ListeningStatisticsService service;
    private static final String BODY = """
            {"songId":10,"playId":"play-1","listenDate":"2027-01-01","listenedSeconds":20,"effectivePlay":true}
            """;

    @BeforeEach
    void setup() {
        context = new AnnotationConfigWebApplicationContext();
        context.setServletContext(new MockServletContext());
        context.register(Config.class); context.refresh();
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
        service = context.getBean(ListeningStatisticsService.class);
        when(context.getBean(AuthSessionService.class).authenticate("user-token")).thenReturn(
                Map.of(JwtClaimsConstant.USER_ID, 7L, JwtClaimsConstant.ROLE, "ROLE_USER"));
        when(context.getBean(AuthSessionService.class).authenticate("admin-token")).thenReturn(
                Map.of(JwtClaimsConstant.USER_ID, 1L, JwtClaimsConstant.ROLE, "ROLE_ADMIN"));
    }

    @AfterEach
    void cleanup() { context.close(); ThreadLocalUtil.remove(); }

    @Test
    void bothEndpointsRequireAuthenticationAndUserRole() throws Exception {
        mvc.perform(get("/play-history/statistics")).andExpect(status().isUnauthorized());
        mvc.perform(post("/play-history/listening").contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isUnauthorized());
        mvc.perform(get("/play-history/statistics").header("Authorization", "admin-token")).andExpect(status().isForbidden());
        mvc.perform(post("/play-history/listening").header("Authorization", "admin-token").contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isForbidden());
        verifyNoInteractions(service);
    }

    @Test
    void authenticatedEndpointsUseServerIdentityAndSerializeTheStatisticsContract() throws Exception {
        when(service.statistics(7)).thenAnswer(call -> {
            assertThat(CurrentUser.id()).isEqualTo(7L);
            return new ListeningStatisticsVO(7, LocalDate.of(2026, 12, 26), LocalDate.of(2027, 1, 1),
                    "Asia/Shanghai", new ListeningStatisticsVO.Overview(), List.of(), List.of());
        });
        doAnswer(call -> { assertThat(CurrentUser.id()).isEqualTo(7L); return null; }).when(service).record(any());
        mvc.perform(get("/play-history/statistics").param("userId", "999").header("Authorization", "user-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.days").value(7))
                .andExpect(jsonPath("$.data.startDate").value("2026-12-26"))
                .andExpect(jsonPath("$.data.overview.listenedSeconds").value(0))
                .andExpect(jsonPath("$.data.topSongs").isArray());
        mvc.perform(post("/play-history/listening").header("Authorization", "user-token")
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isOk());
    }

    @Test
    void malformedOrOutOfBoundsSnapshotsAreRejectedBeforeService() throws Exception {
        for (String body : List.of("{}", BODY.replace("play-1", "invalid key"),
                BODY.replace("Seconds\":20", "Seconds\":-1"), BODY.replace("Seconds\":20", "Seconds\":86401"))) {
            mvc.perform(post("/play-history/listening").header("Authorization", "user-token")
                    .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isBadRequest());
        }
        mvc.perform(get("/play-history/statistics").param("days", "bad").header("Authorization", "user-token"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
}
