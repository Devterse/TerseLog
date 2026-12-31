package com.devterse.terselog.api.image.service;

/**
 * 이미지가 게시글이나 임시저장에서 쓰이는지 확인한다. storedName은 저장 이름(UUID + 확장자)이다.
 * image는 post를 모르므로(계층표) 구현은 config가 조립한다(ImageReferenceConfig). 쓰는 곳이 늘면 여기에 더한다.
 */
public interface ImageReferenceChecker {

    boolean isUsedInPost(String storedName);

    boolean isUsedInDraft(String storedName);

    /** 올린 사람이 넣은 글 중에 이 회원(비로그인이면 null)이 볼 수 있는 글이 있는지 */
    boolean isShownInPost(String storedName, Long uploaderId, Long viewerId);
}
