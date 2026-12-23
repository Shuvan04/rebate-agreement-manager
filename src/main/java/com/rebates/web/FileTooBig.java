package com.rebates.web;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ControllerAdvice;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.ModelAndView;

import java.util.Map;

/** Spring refuses a big upload before it picks a controller, so this cannot be handled in Pages. */
@ControllerAdvice
class FileTooBig {
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ModelAndView show() {
        return new ModelAndView("sales", Map.of("error", "That file is too big. Choose one smaller than 2 MB."),
                HttpStatus.CONTENT_TOO_LARGE);
    }
}
