package com.devterse.terselog.api.chat.exception;

import com.devterse.terselog.api.common.constant.CodeData;
import com.devterse.terselog.api.common.exception.CustomException;

import static com.devterse.terselog.api.chat.constants.ChatCode.*;

public class ChatException extends CustomException {

    public ChatException(CodeData codeData) {
        super(codeData);
    }

    public static ChatException roomNotFound() {
        return new ChatException(CHAT_ROOM_NOT_FOUND);
    }

    public static ChatException accessDenied() {
        return new ChatException(CHAT_ACCESS_DENIED);
    }
}
