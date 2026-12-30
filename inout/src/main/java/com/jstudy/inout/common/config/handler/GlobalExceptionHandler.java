package com.jstudy.inout.common.config.handler;

import java.util.List;
import org.apache.catalina.connector.ClientAbortException;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.context.request.async.AsyncRequestNotUsableException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import com.jstudy.inout.common.dto.ResponseError;
import com.jstudy.inout.common.dto.ResponseResult;
import com.jstudy.inout.common.exception.ErrorCode;
import com.jstudy.inout.common.exception.InoutException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.support.MissingServletRequestPartException;

@RestControllerAdvice
@Slf4j
public class GlobalExceptionHandler {

    @ExceptionHandler(InoutException.class)
    public ResponseEntity<?> handleInoutException(InoutException exception) {
        // 500번대는 업무 거절이 아니라 서버 쪽 문제다 (AI·결제 서비스, 파일, 빠진 설정).
        // 500은 ERROR로, 외부 서비스·설정 문제(502·503·504)는 WARN으로 남기고, 원인을 찾을 수 있게 스택 트레이스를 함께 남긴다.
        // 설정이 빠진 경우처럼 원인 예외가 없는 502~504는 한 줄만 남긴다 (누를 때마다 긴 기록이 쌓이지 않게).
        int status = exception.getStatus();
        if (status >= 500) {
            if (status == 500) {
                log.error("서버 오류: {}", exception.getCode().name(), exception);
            } else if (exception.getCause() != null) {
                log.warn("외부 서비스·설정 문제: {}", exception.getCode().name(), exception);
            } else {
                log.warn("외부 서비스·설정 문제: {}", exception.getCode().name());
            }
            return ResponseResult.fail(exception.getCode(), exception.getMessage());
        }
        // 업무 규칙에 따른 정상 거절이라 오류 코드 이름만 남긴다. 문구에는 금액·이름이 들어갈 수 있어 남기지 않는다.
        // 다른 매장 데이터에 접근하려던 시도는 눈에 띄게 WARN으로 남긴다.
        if (exception.getCode() == ErrorCode.CROSS_STORE_FORBIDDEN) {
            log.warn("업무 거절: {}", exception.getCode().name());
        } else {
            log.info("업무 거절: {}", exception.getCode().name());
        }
        return ResponseResult.fail(exception.getCode(), exception.getMessage());
    }

    @ExceptionHandler(BadCredentialsException.class)
    public ResponseEntity<?> handleBadCredentialsException(BadCredentialsException exception) {
        return ResponseResult.fail(ErrorCode.LOGIN_FAILED);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<?> handleAuthException(AuthenticationException e) {
        log.info("인증 거절: {}", ErrorCode.AUTH_401.name());
        return ResponseResult.fail(ErrorCode.AUTH_401);
    }

    /**
     * 메서드 보안(@PreAuthorize) 거부는 DispatcherServlet 안에서 발생해 필터의 CustomAccessDeniedHandler까지
     * 가지 않는다. 처리하지 않으면 아래 Exception 핸들러가 500으로 응답하므로 URL 규칙과 같은 403으로 맞춘다.
     */
    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<?> handleAccessDeniedException(AccessDeniedException e) {
        log.warn("권한 거절: {}", ErrorCode.AUTH_403.name());
        return ResponseResult.fail(ErrorCode.AUTH_403);
    }

    /** 버전 충돌, 잠금 대기 시간 초과, DB가 교착 상태를 풀려고 취소한 요청. 모두 되돌려졌으니 다시 시도하면 된다 */
    @ExceptionHandler(ConcurrencyFailureException.class)
    public ResponseEntity<?> handleConcurrencyFailure(ConcurrencyFailureException exception) {
        log.warn("Concurrency Conflict ({}): {}", exception.getClass().getSimpleName(), exception.getMessage());
        return ResponseResult.fail(ErrorCode.CONCURRENCY_ERROR);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<?> handleMethodArgumentNotValidException(
            MethodArgumentNotValidException exception) {
        // exception.getMessage()에는 사용자가 입력한 값(rejected value)이 그대로 들어 있어
        // 비밀번호가 로그에 평문으로 남는다. 어느 필드가 어떤 규칙에 걸렸는지만 기록한다.
        log.warn("Validation failed: {}", exception.getBindingResult().getAllErrors().stream()
                .map(e -> (e instanceof FieldError fe ? fe.getField() : e.getObjectName()) + "(" + e.getCode() + ")")
                .toList());
        List<ResponseError> errors = ResponseError.of(exception.getBindingResult().getAllErrors());
        return ResponseResult.failWithData(ErrorCode.VALIDATION_ERROR, errors);
    }

    /** spring.servlet.multipart.max-file-size(10MB)를 넘는 업로드. 처리하지 않으면 500으로 나간다. */
    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<?> handleMaxUploadSizeExceeded(MaxUploadSizeExceededException e) {
        return ResponseResult.fail(ErrorCode.FILE_TOO_LARGE);
    }

    /**
     * 화면이 아닌 곳에서 주소를 잘못 부른 경우(꼭 필요한 값이 빠짐, 값 형식이 틀림, 본문 JSON이 깨짐, 파일 칸이 빠짐).
     * 예전에는 마지막 Exception 처리로 떨어져 500 "서버 오류"로 남아 진짜 서버 문제와 섞였다.
     * 사용자가 넣은 값은 남기지 않고, 어떤 칸이 문제였는지만 남긴다.
     */
    @ExceptionHandler({
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class,
            HttpMessageNotReadableException.class,
            MissingServletRequestPartException.class,
            HttpMediaTypeNotSupportedException.class,
            HttpMediaTypeNotAcceptableException.class,
            MultipartException.class
    })
    public ResponseEntity<?> handleBadRequestFormat(Exception exception) {
        String field = "본문";
        if (exception instanceof MissingServletRequestParameterException e) field = e.getParameterName();
        else if (exception instanceof MethodArgumentTypeMismatchException e) field = e.getName();
        else if (exception instanceof MissingServletRequestPartException e) field = e.getRequestPartName();
        log.info("잘못된 요청: {} ({})", ErrorCode.BAD_REQUEST_FORMAT.name(), field);
        return ResponseResult.fail(ErrorCode.BAD_REQUEST_FORMAT);
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<?> handleMethodNotSupported(HttpRequestMethodNotSupportedException exception) {
        log.info("잘못된 요청: {} ({})", ErrorCode.METHOD_NOT_ALLOWED.name(), exception.getMethod());
        return ResponseResult.fail(ErrorCode.METHOD_NOT_ALLOWED);
    }

    /** 답을 받는 도중에 창을 닫거나 연결이 끊긴 경우. 답을 받을 곳이 없고 고칠 것도 없다. */
    @ExceptionHandler({ClientAbortException.class, AsyncRequestNotUsableException.class})
    public void handleDisconnected(Exception exception) {
        log.debug("연결이 끊겨 답을 보내지 못함: {}", exception.getClass().getSimpleName());
    }

    /** 없는 주소나 없는 사진 파일. 다른 실패와 같은 모양으로 답한다. */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<?> handleNoResourceFoundException(NoResourceFoundException e) {
        return ResponseResult.fail(ErrorCode.ENDPOINT_NOT_FOUND);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<?> handleGlobalException(Exception exception) {
        log.error("Unhandled Exception occurred: ", exception);
        return ResponseResult.fail(ErrorCode.INTERNAL_ERROR);
    }
}