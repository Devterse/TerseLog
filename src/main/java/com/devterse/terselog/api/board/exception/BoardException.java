package com.devterse.terselog.api.board.exception;

import com.devterse.terselog.api.common.constant.CodeData;
import com.devterse.terselog.api.common.exception.CustomException;
import static com.devterse.terselog.api.board.constants.BoardCode.*;

public class BoardException extends CustomException {
    public BoardException(CodeData codeData) {
        super(codeData);
    }

    public static BoardException notFound() {
        return new BoardException(BOARD_NOT_FOUND);
    }

    public static BoardException duplicate() {
        return new BoardException(BOARD_NAME_DUPLICATE);
    }

    public static BoardException hasPosts() {
        return new BoardException(BOARD_HAS_POSTS);
    }

}
