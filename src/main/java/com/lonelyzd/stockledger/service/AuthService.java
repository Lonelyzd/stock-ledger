package com.lonelyzd.stockledger.service;

import com.lonelyzd.stockledger.common.ApiException;
import com.lonelyzd.stockledger.domain.User;
import com.lonelyzd.stockledger.repo.UserRepository;
import com.lonelyzd.stockledger.security.PasswordHasher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.regex.Pattern;

@Service
public class AuthService {

    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[A-Za-z0-9_]{3,32}$");
    private static final int PASSWORD_MIN = 6;
    private static final int PASSWORD_MAX = 128;
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final UserRepository users;

    public AuthService(UserRepository users) {
        this.users = users;
    }

    @Transactional
    public User register(String rawUsername, String rawPassword) {
        String username = rawUsername == null ? "" : rawUsername.trim();
        if (!USERNAME_PATTERN.matcher(username).matches()) {
            throw new ApiException("用户名需为 3-32 位字母、数字或下划线");
        }
        String password = rawPassword == null ? "" : rawPassword;
        if (password.length() < PASSWORD_MIN || password.length() > PASSWORD_MAX) {
            throw new ApiException("密码长度需为 " + PASSWORD_MIN + "-" + PASSWORD_MAX + " 位");
        }
        if (users.findByUsername(username).isPresent()) {
            throw new ApiException(409, "用户名已被占用");
        }

        String createdAt = LocalDateTime.now().format(DATE_TIME);
        long id = users.insert(username, PasswordHasher.hash(password), createdAt);
        // 旧版本遗留的无主数据，交给第一个注册的账户，避免升级后数据“消失”
        users.claimOrphanStocks(id);
        return new User(id, username, createdAt);
    }

    public User login(String rawUsername, String rawPassword) {
        String username = rawUsername == null ? "" : rawUsername.trim();
        String password = rawPassword == null ? "" : rawPassword;
        Optional<User> found = users.findByUsername(username);
        if (found.isEmpty()) {
            throw new ApiException(401, "用户名或密码错误");
        }
        String hash = users.findPasswordHash(found.get().id());
        if (!PasswordHasher.matches(password, hash)) {
            throw new ApiException(401, "用户名或密码错误");
        }
        return found.get();
    }

    public User require(long userId) {
        return users.findById(userId)
                .orElseThrow(() -> new ApiException(401, "登录状态已失效，请重新登录"));
    }
}
