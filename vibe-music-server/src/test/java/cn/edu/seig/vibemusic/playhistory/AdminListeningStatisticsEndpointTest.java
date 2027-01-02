package cn.edu.seig.vibemusic.playhistory;

import cn.edu.seig.vibemusic.config.CorsConfig;
import cn.edu.seig.vibemusic.config.RolePathPermissionsConfig;
import cn.edu.seig.vibemusic.config.RolePermissionManager;
import cn.edu.seig.vibemusic.config.WebConfig;
import cn.edu.seig.vibemusic.constant.JwtClaimsConstant;
import cn.edu.seig.vibemusic.controller.AdminListeningStatisticsController;
import cn.edu.seig.vibemusic.handler.GlobalExceptionHandler;
import cn.edu.seig.vibemusic.interceptor.LoginInterceptor;
import cn.edu.seig.vibemusic.interceptor.RateLimitInterceptor;
import cn.edu.seig.vibemusic.model.vo.AdminListeningStatisticsVO;
import cn.edu.seig.vibemusic.model.vo.ListeningStatisticsVO;
import cn.edu.seig.vibemusic.security.AuthSessionService;
import cn.edu.seig.vibemusic.security.CurrentUser;
import cn.edu.seig.vibemusic.security.RedisRateLimiter;
import cn.edu.seig.vibemusic.service.AdminListeningStatisticsService;
import cn.edu.seig.vibemusic.util.ThreadLocalUtil;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Production controller, WebConfig, login interceptor and role manager. */
class AdminListeningStatisticsEndpointTest {
    @Configuration @EnableWebMvc
    @Import({WebConfig.class,CorsConfig.class,LoginInterceptor.class,
            AdminListeningStatisticsController.class,GlobalExceptionHandler.class})
    static class Config {
        @Bean ObjectMapper mapper(){return new ObjectMapper().findAndRegisterModules();}
        @Bean AuthSessionService sessions(){return mock(AuthSessionService.class);}
        @Bean AdminListeningStatisticsService statistics(){return mock(AdminListeningStatisticsService.class);}
        @Bean RolePermissionManager permissions(){
            var paths=new RolePathPermissionsConfig();
            paths.setPermissions(Map.of("ROLE_USER",List.of("/play-history/","/user/"),"ROLE_ADMIN",List.of("/admin/")));
            return new RolePermissionManager(paths);
        }
        @Bean RateLimitInterceptor limits(ObjectMapper mapper){return new RateLimitInterceptor(mock(RedisRateLimiter.class),mapper);}
    }
    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;
    private AdminListeningStatisticsService service;
    private static final String ROOT="/admin/listening-statistics/users";

    @BeforeEach void setup(){
        context=new AnnotationConfigWebApplicationContext();context.setServletContext(new MockServletContext());
        context.register(Config.class);context.refresh();mvc=MockMvcBuilders.webAppContextSetup(context).build();
        service=context.getBean(AdminListeningStatisticsService.class);
        var sessions=context.getBean(AuthSessionService.class);
        when(sessions.authenticate("user-token")).thenReturn(Map.of(JwtClaimsConstant.USER_ID,7L,JwtClaimsConstant.ROLE,"ROLE_USER"));
        when(sessions.authenticate("admin-token")).thenReturn(Map.of(JwtClaimsConstant.ADMIN_ID,1L,JwtClaimsConstant.ROLE,"ROLE_ADMIN"));
    }
    @AfterEach void cleanup(){context.close();ThreadLocalUtil.remove();}

    @Test void anonymousAndUserRolesCannotReadAnyUsersStatistics() throws Exception {
        for(String path:List.of(ROOT,ROOT+"/7")){
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).header("Authorization","user-token")).andExpect(status().isForbidden());
        }
        verifyNoInteractions(service);
    }

    @Test void administratorReceivesOnlyTheExplicitReadContract() throws Exception {
        var user=new AdminListeningStatisticsVO.UserSummary();user.setUserId(7L);user.setUsername("listener");
        when(service.users(7,null,"time",1,20)).thenAnswer(call->{
            assertThat(CurrentUser.requireAdminId()).isEqualTo(1);
            return new AdminListeningStatisticsVO.Users(7,LocalDate.of(2026,12,27),LocalDate.of(2027,1,2),"Asia/Shanghai",1,List.of(user));
        });
        var statistics=new ListeningStatisticsVO(7,LocalDate.of(2026,12,27),LocalDate.of(2027,1,2),
                "Asia/Shanghai",new ListeningStatisticsVO.Overview(),List.of(),List.of());
        when(service.detail(7,30)).thenReturn(new AdminListeningStatisticsVO.Detail(user,statistics,List.of()));
        mvc.perform(get(ROOT).header("Authorization","admin-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.startDate").value("2026-12-27"))
                .andExpect(jsonPath("$.data.items[0].userId").value(7))
                .andExpect(jsonPath("$.data.items[0].listenedSeconds").value(0))
                .andExpect(jsonPath("$.data.items[0].password").doesNotExist())
                .andExpect(jsonPath("$.data.items[0].email").doesNotExist());
        mvc.perform(get(ROOT+"/7").param("days","30").header("Authorization","admin-token"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.user.username").value("listener"))
                .andExpect(jsonPath("$.data.statistics.daily").isArray()).andExpect(jsonPath("$.data.topArtists").isArray());
        assertThat((Object) ThreadLocalUtil.get()).isNull();
    }

    @Test void bindsPaginationAndRejectsMalformedArgumentsBeforeTheService() throws Exception {
        mvc.perform(get(ROOT).param("days","30").param("keyword","beta").param("sort","plays")
                .param("pageNum","2").param("pageSize","10").header("Authorization","admin-token")).andExpect(status().isOk());
        verify(service).users(30,"beta","plays",2,10);
        clearInvocations(service);
        mvc.perform(get(ROOT).param("pageNum","bad").header("Authorization","admin-token")).andExpect(status().isBadRequest());
        mvc.perform(get(ROOT+"/bad").header("Authorization","admin-token")).andExpect(status().isBadRequest());
        verifyNoInteractions(service);
    }
}
