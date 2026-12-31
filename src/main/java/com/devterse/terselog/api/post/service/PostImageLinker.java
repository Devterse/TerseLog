package com.devterse.terselog.api.post.service;

import com.devterse.terselog.api.post.entity.Post;
import com.devterse.terselog.api.post.entity.PostImage;
import com.devterse.terselog.api.post.repository.PostImageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** 글 본문에 든 이미지를 기록한다. 글을 저장하는 트랜잭션 안에서만 부른다(수정은 게시글 행 락을 잡은 뒤). */
@Component
@RequiredArgsConstructor
class PostImageLinker {

    // 이미지 저장 이름(UUID + 확장자). 서버가 만드는 이름은 소문자다
    private static final Pattern STORED_NAME = Pattern.compile("[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}\\.[a-z]{3,4}");

    private final PostImageRepository postImageRepository;

    void linkNew(Post post, Long writerId) {
        link(post, namesIn(post.getContent()), writerId);
    }

    // 이미 있던 이미지는 처음 넣은 사람을 그대로 둔다. 관리자가 남의 글을 고쳐도 작성자가 넣은 이미지가 계속 보이고,
    // 작성자가 적어 둔 남의 이미지 주소가 관리자가 넣은 것으로 바뀌지도 않는다
    void relink(Post post, Long editorId) {
        Set<String> names = namesIn(post.getContent());
        List<PostImage> linked = postImageRepository.findByPostId(post.getId());
        postImageRepository.deleteAll(linked.stream().filter(image -> !names.contains(image.getStoredName())).toList());
        linked.forEach(image -> names.remove(image.getStoredName()));
        link(post, names, editorId);
    }

    private void link(Post post, Set<String> names, Long userId) {
        postImageRepository.saveAll(names.stream()
                .map(name -> PostImage.builder().post(post).storedName(name).userId(userId).build())
                .toList());
    }

    private static Set<String> namesIn(String content) {
        return STORED_NAME.matcher(content).results().map(MatchResult::group).collect(Collectors.toCollection(HashSet::new));
    }
}
