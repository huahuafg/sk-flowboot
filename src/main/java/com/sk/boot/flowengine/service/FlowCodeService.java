package com.sk.boot.flowengine.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * 流程编码取号服务
 * <p>
 * 流程编码规则：F-yyyyMM-xxxxx（5 位月内序号，每月从 00001 重新开始）。
 * 序号存于 flow_code_seq 序列表，取号通过 INSERT ... ON DUPLICATE KEY UPDATE
 * 配合 LAST_INSERT_ID() 在同一连接内原子递增，保证并发安全、删除流程不复用编号。
 * </p>
 *
 * @author sk
 */
@Service
@RequiredArgsConstructor
public class FlowCodeService {

    private final JdbcTemplate jdbcTemplate;

    private static final String UPSERT_SQL =
            "INSERT INTO flow_code_seq (seq_type, period, current_val) VALUES ('FLOW', ?, LAST_INSERT_ID(1)) "
            + "ON DUPLICATE KEY UPDATE current_val = LAST_INSERT_ID(current_val + 1)";

    /**
     * 取下一个流程编码，如 F-202608-00001。
     * <p>原子性说明：upsert 与 LAST_INSERT_ID() 读取必须在同一连接，
     * 故使用 ConnectionCallback 而非两条独立 JdbcTemplate 语句（连接池会导致会话变量丢失）。</p>
     */
    public String nextFlowCode() {
        String period = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
        String code = jdbcTemplate.execute((Connection con) -> {
            try (PreparedStatement ps = con.prepareStatement(UPSERT_SQL)) {
                ps.setString(1, period);
                ps.executeUpdate();
            }
            try (Statement st = con.createStatement(); ResultSet rs = st.executeQuery("SELECT LAST_INSERT_ID()")) {
                rs.next();
                return "F-" + period + "-" + String.format("%05d", rs.getLong(1));
            }
        });
        return code;
    }
}
