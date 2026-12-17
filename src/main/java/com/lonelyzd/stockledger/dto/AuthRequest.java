package com.lonelyzd.stockledger.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record AuthRequest(
        @NotBlank(message = "用户名不能为空")
        @Size(max = 32, message = "用户名最长 32 位")
        String username,

        @NotBlank(message = "密码不能为空")
        @Size(max = 128, message = "密码最长 128 位")
        String password) {
}
