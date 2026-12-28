package com.kustacks.kuring.notice.adapter.out.persistence;

import com.kustacks.kuring.notice.domain.CategoryName;
import com.kustacks.kuring.notice.domain.DepartmentName;
import com.kustacks.kuring.notice.domain.DepartmentNotice;
import com.kustacks.kuring.notice.domain.Notice;
import com.kustacks.kuring.notice.domain.NoticeViewSnapshot;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.List;
import java.util.Map;

@Repository
@RequiredArgsConstructor
class NoticeJdbcRepository {

    private final JdbcTemplate jdbcTemplate;

    @Transactional
    public void saveAllCategoryNotices(List<Notice> notices) {
        jdbcTemplate.batchUpdate("INSERT INTO notice (article_id, category_name, important, embedded, posted_dt, subject, updated_dt, url, graduated, dtype, view_count) values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                new BatchPreparedStatementSetter() {
                    @Override
                    public void setValues(PreparedStatement ps, int i) throws SQLException {
                        Notice notice = notices.get(i);
                        ps.setString(1, notice.getArticleId());
                        ps.setString(2, notice.getCategoryName().toUpperCase());
                        ps.setInt(3, notice.isImportant() ? 1 : 0);
                        ps.setInt(4, notice.isEmbedded() ? 1 : 0);
                        ps.setString(5, notice.getPostedDate());
                        ps.setString(6, notice.getSubject());
                        ps.setString(7, notice.getUpdatedDate());
                        ps.setString(8, notice.getUrl());
                        ps.setNull(9, Types.BOOLEAN);
                        ps.setString(10, "Notice");
                        ps.setInt(11, notice.getViewCount());
                    }

                    @Override
                    public int getBatchSize() {
                        return notices.size();
                    }
                });
    }

    @Transactional
    public void saveAllDepartmentNotices(List<DepartmentNotice> departmentNotices) {
        jdbcTemplate.batchUpdate(
                "INSERT INTO notice (article_id, category_name, important, embedded, posted_dt, subject, updated_dt, url, department_name, graduated, dtype, view_count) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                new BatchPreparedStatementSetter() {
                    @Override
                    public void setValues(PreparedStatement ps, int i) throws SQLException {
                        DepartmentNotice departmentNotice = departmentNotices.get(i);
                        ps.setString(1, departmentNotice.getArticleId());
                        ps.setString(2, departmentNotice.getCategoryName().toUpperCase());
                        ps.setInt(3, departmentNotice.isImportant() ? 1 : 0);
                        ps.setInt(4, departmentNotice.isEmbedded() ? 1 : 0);
                        ps.setString(5, departmentNotice.getPostedDate());
                        ps.setString(6, departmentNotice.getSubject());
                        ps.setString(7, departmentNotice.getUpdatedDate());
                        ps.setString(8, departmentNotice.getUrl());
                        ps.setString(9, DepartmentName.fromName(departmentNotice.getDepartmentName()).name());
                        ps.setBoolean(10, departmentNotice.getGraduated());
                        ps.setString(11, "DepartmentNotice");
                        ps.setInt(12, departmentNotice.getViewCount());
                    }

                    @Override
                    public int getBatchSize() {
                        return departmentNotices.size();
                    }
                });
    }

    @Transactional
    public void saveAllViewSnapshots(List<NoticeViewSnapshot> snapshots) {
        jdbcTemplate.batchUpdate("INSERT INTO notice_view_snapshot (category_name, article_id, view_count, recorded_at) VALUES (?, ?, ?, ?)",
                new BatchPreparedStatementSetter() {
                    @Override
                    public void setValues(PreparedStatement ps, int i) throws SQLException {
                        NoticeViewSnapshot snapshot = snapshots.get(i);
                        ps.setString(1, snapshot.getCategoryName().name());
                        ps.setString(2, snapshot.getArticleId());
                        ps.setInt(3, snapshot.getViewCount());
                        ps.setTimestamp(4, Timestamp.valueOf(snapshot.getRecordedAt()));
                    }

                    @Override
                    public int getBatchSize() {
                        return snapshots.size();
                    }
                });
    }

    @Transactional
    public void updateViewCounts(CategoryName categoryName, Map<String, Integer> viewCounts) {
        if (viewCounts.isEmpty()) {
            return;
        }

        // (category_name, article_id) 인덱스로 공지마다 바로 찾아 갱신한다
        List<Map.Entry<String, Integer>> viewCountEntries = List.copyOf(viewCounts.entrySet());
        jdbcTemplate.batchUpdate("UPDATE notice SET view_count = ? WHERE category_name = ? AND article_id = ?",
                new BatchPreparedStatementSetter() {
                    @Override
                    public void setValues(PreparedStatement ps, int i) throws SQLException {
                        Map.Entry<String, Integer> viewCountEntry = viewCountEntries.get(i);
                        ps.setInt(1, viewCountEntry.getValue());
                        ps.setString(2, categoryName.name());
                        ps.setString(3, viewCountEntry.getKey());
                    }

                    @Override
                    public int getBatchSize() {
                        return viewCountEntries.size();
                    }
                });
    }
}
