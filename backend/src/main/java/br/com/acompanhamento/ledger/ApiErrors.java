package br.com.acompanhamento.ledger;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Do not log rejected financial request bodies or values. */
@RestControllerAdvice
public class ApiErrors {
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<Void> invalidBody() {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).build();
    }
}
