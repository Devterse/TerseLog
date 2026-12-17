package com.devterse.terselog.api.image.exception;

import com.devterse.terselog.api.common.constant.CodeData;
import com.devterse.terselog.api.common.exception.CustomException;

import static com.devterse.terselog.api.image.constants.ImageCode.*;

public class ImageException extends CustomException {

    public ImageException(CodeData codeData) {
        super(codeData);
    }

    public static ImageException empty() {
        return new ImageException(IMAGE_EMPTY);
    }

    public static ImageException unsupportedType() {
        return new ImageException(IMAGE_UNSUPPORTED_TYPE);
    }

    public static ImageException uploadFailed() {
        return new ImageException(IMAGE_UPLOAD_FAILED);
    }

    public static ImageException invalid() {
        return new ImageException(IMAGE_INVALID);
    }

    public static ImageException tooManyPixels() {
        return new ImageException(IMAGE_TOO_MANY_PIXELS);
    }

    public static ImageException dailyLimitExceeded() {
        return new ImageException(IMAGE_DAILY_LIMIT_EXCEEDED);
    }

    public static ImageException processingBusy() {
        return new ImageException(IMAGE_PROCESSING_BUSY);
    }

    public static ImageException notFound() {
        return new ImageException(IMAGE_NOT_FOUND);
    }

    public static ImageException inUse() {
        return new ImageException(IMAGE_IN_USE);
    }

    public static ImageException deleteFailed() {
        return new ImageException(IMAGE_DELETE_FAILED);
    }
}
