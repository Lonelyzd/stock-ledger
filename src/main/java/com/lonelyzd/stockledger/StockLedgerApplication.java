package com.lonelyzd.stockledger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

@SpringBootApplication
public class StockLedgerApplication {

    private static final Logger log = LoggerFactory.getLogger(StockLedgerApplication.class);

    public static void main(String[] args) {
        prepareDatabaseDirectory();
        SpringApplication.run(StockLedgerApplication.class, args);
    }

    /**
     * 首次启动时确保 SQLite 文件所在目录存在。目录创建失败不阻断启动，
     * 交给数据源初始化暴露真实原因。
     */
    private static void prepareDatabaseDirectory() {
        String dbPath = System.getenv().getOrDefault("DB_PATH", "./data/portfolio.db");
        try {
            Path parent = Path.of(dbPath).toAbsolutePath().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
        } catch (IOException | RuntimeException ex) {
            log.warn("无法创建数据库目录：{}，将继续尝试启动", dbPath, ex);
        }
    }
}
