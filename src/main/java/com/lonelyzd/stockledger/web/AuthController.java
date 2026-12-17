package com.lonelyzd.stockledger.web;

import com.lonelyzd.stockledger.common.ApiException;
import com.lonelyzd.stockledger.domain.User;
import com.lonelyzd.stockledger.dto.AuthRequest;
import com.lonelyzd.stockledger.dto.UserResponse;
import com.lonelyzd.stockledger.service.AuthService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private static final int SESSION_SECONDS = 7 * 24 * 60 * 60;

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public ResponseEntity<UserResponse> register(@Valid @RequestBody AuthRequest request,
                                                 HttpServletRequest http) {
        User user = authService.register(request.username(), request.password());
        bindSession(http, user.id());
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new UserResponse(user.id(), user.username()));
    }

    @PostMapping("/login")
    public UserResponse login(@Valid @RequestBody AuthRequest request, HttpServletRequest http) {
        User user = authService.login(request.username(), request.password());
        bindSession(http, user.id());
        return new UserResponse(user.id(), user.username());
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest http) {
        HttpSession session = http.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        return ResponseEntity.noContent().build();
    }

    /** 页面初始化时用：未登录返回 401，前端据此显示登录框。 */
    @GetMapping("/me")
    public UserResponse me(HttpServletRequest http) {
        HttpSession session = http.getSession(false);
        Object value = session == null ? null : session.getAttribute(AuthInterceptor.SESSION_USER_ID);
        if (!(value instanceof Long userId)) {
            throw new ApiException(401, "未登录");
        }
        User user = authService.require(userId);
        return new UserResponse(user.id(), user.username());
    }

    /** 登录成功后换新 session，避免会话固定攻击。 */
    private static void bindSession(HttpServletRequest http, long userId) {
        HttpSession existing = http.getSession(false);
        if (existing != null) {
            existing.invalidate();
        }
        HttpSession session = http.getSession(true);
        session.setAttribute(AuthInterceptor.SESSION_USER_ID, userId);
        session.setMaxInactiveInterval(SESSION_SECONDS);
    }
}
