package com.devterse.terselog.api.image.service;

/**
 * 이미지가 어딘가(게시글 본문)에서 쓰이는지 확인한다.
 * image는 post를 모르므로(계층표) 구현은 config가 조립한다(ImageReferenceConfig). 쓰는 곳이 늘면 구현만 바꾼다.
 */
@FunctionalInterface
public interface ImageReferenceChecker {

    /** 저장 이름(UUID + 확장자)이 들어간 곳이 있으면 true */
    boolean isReferenced(String storedName);
}
