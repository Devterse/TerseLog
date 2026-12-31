package com.devterse.terselog.api.config;

import com.devterse.terselog.api.auth.jwt.JwtUtil;
import com.devterse.terselog.api.board.entity.Board;
import com.devterse.terselog.api.board.repository.BoardRepository;
import com.devterse.terselog.api.image.entity.Image;
import com.devterse.terselog.api.image.repository.ImageRepository;
import com.devterse.terselog.api.post.constants.PostVisibility;
import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.entity.PostImage;
import com.devterse.terselog.api.post.repository.PostImageRepository;
import com.devterse.terselog.api.post.repository.PostRepository;
import com.devterse.terselog.api.user.constants.Role;
import com.devterse.terselog.api.user.entity.User;
import com.devterse.terselog.api.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 이미지 파일 제공(ImageResourceConfig)의 권한과 캐시 헤더를 실제 보안 필터로 확인한다. 테스트 전용 MariaDB·Redis가 필요하다.
 * 설정을 바꾸지 않고 다른 MockMvc 테스트와 같은 컨텍스트를 쓴다(컨텍스트가 늘면 DB 연결 풀도 늘어 연결 상한을 넘는다).
 * 만든 파일과 행은 끝나고 지운다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class ImageResourceDbTest {

    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G'};

    @Autowired MockMvc mockMvc;
    @Autowired JwtUtil jwtUtil;
    @Autowired UserRepository userRepository;
    @Autowired BoardRepository boardRepository;
    @Autowired PostRepository postRepository;
    @Autowired PostImageRepository postImageRepository;
    @Autowired ImageRepository imageRepository;
    @Value("${app.image.upload-dir}") String uploadDir;

    User author;
    User admin;
    Board board;
    Post post;
    Image image;
    Path file;

    @BeforeEach
    void setUp() throws IOException {
        author = newUser(Role.USER);
        admin = newUser(Role.ADMIN);
        board = boardRepository.save(Board.builder().name("b" + UUID.randomUUID()).description("d").build());
        String name = UUID.randomUUID() + ".png";
        image = imageRepository.save(Image.builder().storedName(name).userId(author.getId()).build());
        file = Files.write(Files.createDirectories(Path.of(uploadDir)).resolve(name), PNG);
    }

    @AfterEach
    void tearDown() throws IOException {
        Files.deleteIfExists(file);
        imageRepository.delete(image);
        if (post != null) {
            postRepository.deleteById(post.getId());
        }
        boardRepository.delete(board);
        userRepository.delete(author);
        userRepository.delete(admin);
    }

    private User newUser(Role role) {
        String u = UUID.randomUUID().toString().substring(0, 8);
        return userRepository.save(User.builder().email(u + "@t.com").nickname("n" + u).password("pw").roles(Set.of(role)).build());
    }

    private void usedIn(PostVisibility visibility) {
        post = postRepository.save(Post.builder().title("t").content("c").board(board).user(author).visibility(visibility).build());
        postImageRepository.save(PostImage.builder().post(post).storedName(image.getStoredName()).userId(author.getId()).build());
    }

    // user가 null이면 비로그인
    private ResultActions open(User user) throws Exception {
        var request = get("/images/" + image.getStoredName()).accept("image/avif,image/webp,image/*,*/*;q=0.8");
        if (user != null) {
            request.header(HttpHeaders.AUTHORIZATION, "Bearer " + jwtUtil.createAccessToken(user.getId(), user.getTokenVersion()));
        }
        return mockMvc.perform(request);
    }

    @Test
    @DisplayName("공개 글의 이미지는 누구나 보고, 설정한 기간(1일)만 브라우저에 캐시한다")
    void publicPost() throws Exception {
        usedIn(PostVisibility.PUBLIC);

        open(null).andExpect(status().isOk())
                .andExpect(content().contentType("image/png")).andExpect(content().bytes(PNG))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "max-age=86400, private"));
    }

    @Test
    @DisplayName("캐시 기간이 지나 다시 확인할 때 바뀌지 않았으면 304로 본문 없이 응답한다")
    void unchangedImage_revalidatesWith304() throws Exception {
        usedIn(PostVisibility.PUBLIC);
        MvcResult first = open(null).andExpect(status().isOk()).andReturn();
        String lastModified = first.getResponse().getHeader(HttpHeaders.LAST_MODIFIED);

        mockMvc.perform(get("/images/" + image.getStoredName()).header(HttpHeaders.IF_MODIFIED_SINCE, lastModified))
                .andExpect(status().isNotModified());
    }

    @Test
    @DisplayName("나만 보기 글의 이미지는 작성자만 캐시 없이 보고, 비로그인과 관리자에게는 없는 이미지다")
    void privatePost() throws Exception {
        usedIn(PostVisibility.PRIVATE);

        open(author).andExpect(status().isOk()).andExpect(content().bytes(PNG))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
        for (User stranger : new User[]{null, admin}) {
            open(stranger).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("i018"))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
        }
    }

    @Test
    @DisplayName("아직 글에 넣지 않은 이미지(임시저장 포함)는 올린 사람만 본다")
    void notInPost() throws Exception {
        open(author).andExpect(status().isOk());
        open(null).andExpect(status().isNotFound()).andExpect(jsonPath("$.code").value("i018"));
    }

    @Test
    @DisplayName("기록은 있는데 파일이 없으면 404이고, 파일이 돌아왔을 때 바로 보이게 캐시하지 않는다")
    void missingFile_isNotCached() throws Exception {
        usedIn(PostVisibility.PUBLIC);
        Files.delete(file);

        open(null).andExpect(status().isNotFound()).andExpect(header().string(HttpHeaders.CACHE_CONTROL, containsString("no-store")));
    }
}
