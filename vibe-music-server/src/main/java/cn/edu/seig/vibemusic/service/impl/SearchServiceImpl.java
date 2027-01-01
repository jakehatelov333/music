package cn.edu.seig.vibemusic.service.impl;

import cn.edu.seig.vibemusic.mapper.SearchMapper;
import cn.edu.seig.vibemusic.mapper.UserFavoriteMapper;
import cn.edu.seig.vibemusic.model.vo.ArtistVO;
import cn.edu.seig.vibemusic.model.vo.AlbumVO;
import cn.edu.seig.vibemusic.model.vo.GlobalSearchVO;
import cn.edu.seig.vibemusic.model.vo.PlaylistVO;
import cn.edu.seig.vibemusic.model.vo.SongVO;
import cn.edu.seig.vibemusic.result.Result;
import cn.edu.seig.vibemusic.security.CurrentUser;
import cn.edu.seig.vibemusic.service.ISearchService;
import cn.edu.seig.vibemusic.service.SongArtistService;
import cn.edu.seig.vibemusic.service.SongFavoriteStatus;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.Collections;
import java.util.List;

/**
 * 全局音乐搜索服务实现。
 */
@Service
public class SearchServiceImpl implements ISearchService {

    private static final int MAX_LIMIT = 50;

    @Autowired
    private SearchMapper searchMapper;

    @Autowired
    private UserFavoriteMapper userFavoriteMapper;

    @Autowired
    private SongArtistService songArtistService;

    @Override
    public Result<GlobalSearchVO> search(String keyword, int limit, HttpServletRequest request) {
        String normalizedKeyword = keyword == null ? "" : keyword.trim();
        if (normalizedKeyword.isEmpty()) {
            return Result.success(emptyResult());
        }

        int safeLimit = Math.max(1, Math.min(limit, MAX_LIMIT));
        List<SongVO> songs = searchMapper.searchSongs(normalizedKeyword, safeLimit);
        List<ArtistVO> artists = searchMapper.searchArtists(normalizedKeyword, safeLimit);
        List<AlbumVO> albums = searchMapper.searchAlbums(normalizedKeyword, safeLimit);
        List<PlaylistVO> playlists = searchMapper.searchPlaylists(normalizedKeyword, safeLimit);

        SongFavoriteStatus.apply(songs, CurrentUser.optionalUserId(), userFavoriteMapper);
        // 结构化歌手列表：独立批量查询，主搜索 SQL 保持零 JOIN。
        songArtistService.attachArtists(songs);

        GlobalSearchVO result = new GlobalSearchVO();
        result.setSongs(songs);
        result.setArtists(artists);
        result.setAlbums(albums);
        result.setPlaylists(playlists);
        return Result.success(result);
    }

    private GlobalSearchVO emptyResult() {
        GlobalSearchVO result = new GlobalSearchVO();
        result.setSongs(Collections.emptyList());
        result.setArtists(Collections.emptyList());
        result.setAlbums(Collections.emptyList());
        result.setPlaylists(Collections.emptyList());
        return result;
    }
}
