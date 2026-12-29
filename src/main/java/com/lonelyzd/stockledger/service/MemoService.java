package com.lonelyzd.stockledger.service;

import com.lonelyzd.stockledger.common.ApiException;
import com.lonelyzd.stockledger.domain.Memo;
import com.lonelyzd.stockledger.dto.MemoRequest;
import com.lonelyzd.stockledger.dto.MemoResponse;
import com.lonelyzd.stockledger.dto.MemoStatusRequest;
import com.lonelyzd.stockledger.repo.MemoRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * 备忘录服务：记录某只股票在什么价位买入 / 卖出，支持多条、有效期与状态（待办 / 已完成 / 已取消）。
 *
 * <p>不参与导入导出，也不影响持仓、交易流水与分红。
 */
@Service
public class MemoService {

    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final String SIDE_BUY = "buy";
    private static final String SIDE_SELL = "sell";
    private static final String STATUS_PENDING = "pending";
    private static final String STATUS_DONE = "done";
    private static final String STATUS_CANCELED = "canceled";

    private final MemoRepository repo;

    public MemoService(MemoRepository repo) {
        this.repo = repo;
    }

    @Transactional(readOnly = true)
    public MemoResponse list(long userId) {
        return new MemoResponse(repo.findAll(userId));
    }

    @Transactional
    public long create(long userId, MemoRequest req) {
        String side = normalizeSide(req.side());
        String status = normalizeStatus(req.status(), STATUS_PENDING);
        String expireDate = normalizeExpireDate(req.expireDate());
        BigDecimal price = normalizePrice(req.price());
        String now = now();

        Memo memo = new Memo(null,
                req.code().trim(),
                req.name().trim(),
                blankToDefault(req.market(), "A股"),
                side, price,
                req.quantity(),
                expireDate,
                status,
                blankToNull(req.note()),
                now, now,
                STATUS_DONE.equals(status) ? now : null);
        return repo.insert(userId, memo);
    }

    @Transactional
    public void update(long userId, long id, MemoRequest req) {
        Memo existing = requireMemo(userId, id);
        String side = normalizeSide(req.side());
        String status = normalizeStatus(req.status(), existing.status());
        String expireDate = normalizeExpireDate(req.expireDate());
        BigDecimal price = normalizePrice(req.price());
        String now = now();

        Memo updated = new Memo(existing.id(),
                req.code().trim(),
                req.name().trim(),
                blankToDefault(req.market(), "A股"),
                side, price,
                req.quantity(),
                expireDate,
                status,
                blankToNull(req.note()),
                existing.createdAt(),
                now,
                doneAtFor(status, existing.doneAt(), now));
        if (repo.update(userId, id, updated) == 0) {
            throw new ApiException(404, "备忘录不存在");
        }
    }

    @Transactional
    public void updateStatus(long userId, long id, MemoStatusRequest req) {
        Memo existing = requireMemo(userId, id);
        String status = normalizeStatus(req == null ? null : req.status(), null);
        if (status == null) {
            throw new ApiException("状态不能为空");
        }
        String now = now();
        String doneAt = doneAtFor(status, existing.doneAt(), now);
        if (repo.updateStatus(userId, id, status, doneAt, now) == 0) {
            throw new ApiException(404, "备忘录不存在");
        }
    }

    @Transactional
    public void delete(long userId, long id) {
        requireMemo(userId, id);
        if (repo.delete(userId, id) == 0) {
            throw new ApiException(404, "备忘录不存在");
        }
    }

    // ==================== 内部工具 ====================

    private Memo requireMemo(long userId, long id) {
        return repo.findById(userId, id).orElseThrow(() -> new ApiException(404, "备忘录不存在"));
    }

    private static String normalizeSide(String raw) {
        String side = raw == null ? "" : raw.trim();
        if (!SIDE_BUY.equals(side) && !SIDE_SELL.equals(side)) {
            throw new ApiException("买卖方向只能为 buy 或 sell");
        }
        return side;
    }

    /** 合法状态限定为 pending / done / canceled；为空时用 fallback（可为 null，由调用方处理）。 */
    private static String normalizeStatus(String raw, String fallback) {
        String status = raw == null ? "" : raw.trim();
        if (status.isEmpty()) {
            return fallback;
        }
        if (!STATUS_PENDING.equals(status) && !STATUS_DONE.equals(status)
                && !STATUS_CANCELED.equals(status)) {
            throw new ApiException("状态只能为 pending、done 或 canceled");
        }
        return status;
    }

    /** 完成时间：状态为已完成时保留原完成时间或写入当前时间，否则清空。 */
    private static String doneAtFor(String status, String existingDoneAt, String now) {
        if (!STATUS_DONE.equals(status)) {
            return null;
        }
        return existingDoneAt == null || existingDoneAt.isBlank() ? now : existingDoneAt;
    }

    private static String normalizeExpireDate(String raw) {
        String value = blankToNull(raw);
        if (value == null) {
            return null;
        }
        try {
            LocalDate.parse(value);
        } catch (DateTimeParseException ex) {
            throw new ApiException("有效期格式应为 YYYY-MM-DD");
        }
        return value;
    }

    private static BigDecimal normalizePrice(BigDecimal price) {
        if (price == null) {
            throw new ApiException("目标价位不能为空");
        }
        return new BigDecimal(price.setScale(4, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String blankToDefault(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }

    private static String now() {
        return LocalDateTime.now().format(DATE_TIME);
    }
}
