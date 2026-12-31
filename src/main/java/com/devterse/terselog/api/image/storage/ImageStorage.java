package com.devterse.terselog.api.image.storage;

import java.io.IOException;
import java.io.InputStream;

/**
 * 이미지 저장소. 지금은 로컬 디스크(LocalImageStorage)에 저장하고,
 * S3 같은 외부 저장소로 바꿀 때는 이 인터페이스의 구현체만 바꾼다.
 */
public interface ImageStorage {

    /**
     * 파일을 저장하고 클라이언트가 접근할 주소를 돌려준다.
     *
     * @param filename 서버가 만든 파일 이름(UUID + 확장자). 경로 구분자를 포함하지 않는다
     */
    String store(InputStream content, String filename) throws IOException;

    boolean exists(String filename);

    /**
     * 파일을 지운다. 없으면 아무 일도 하지 않는다(멱등: 삭제 API와 정리 작업이 겹쳐도 된다).
     *
     * @param filename store에 넘긴 파일 이름
     */
    void delete(String filename) throws IOException;
}
