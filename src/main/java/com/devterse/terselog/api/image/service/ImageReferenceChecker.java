package com.devterse.terselog.api.image.service;

/**
 * 이미지가 게시글이나 임시저장 본문에서 쓰이는지 확인한다. 인자는 저장 이름(UUID + 확장자)이다.
 * image는 post를 모르므로(계층표) 구현은 config가 조립한다(ImageReferenceConfig). 쓰는 곳이 늘면 여기에 더한다.
 */
public interface ImageReferenceChecker {

    boolean isUsedInPost(String storedName);

    boolean isUsedInDraft(String storedName);
}
