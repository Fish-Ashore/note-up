package com.noteup.repo;

import com.noteup.model.GraphLink;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

/**
 * 笔记双链（wiki link）数据访问层，对应 {@code link} 表。
 *
 * <p>索引器解析 Markdown 时，会把 {@code [[目标标题]]} 拆成一条记录：
 * {@code source_note_id} 指向来源笔记，{@code target_title} 保存书写时的原始标题，
 * {@code target_note_id} 在目标笔记存在时回填。反向链接查询依赖 {@code target_note_id}，
 * 因此目标笔记新建或改名后需要重建链接关系。</p>
 */
@Repository
public class LinkRepository {

    private final JdbcTemplate jdbc;

    /**
     * 构造仓储并注入 JDBC 模板。
     *
     * @param jdbc 已配置 SQLite 数据源的 JDBC 模板
     */
    public LinkRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 删除某篇笔记的全部出链记录，通常在重建该笔记索引前先清空旧数据。
     *
     * @param sourceNoteId 来源笔记 ID
     */
    public void clearForSource(long sourceNoteId) {
        jdbc.update("DELETE FROM link WHERE source_note_id = ?", sourceNoteId);
    }

    /**
     * 写入一条出链记录。
     *
     * @param sourceNoteId 来源笔记 ID
     * @param targetTitle  链接中书写的目标标题（未解析）
     * @param targetNoteId 解析到的目标笔记 ID，目标尚不存在时为 {@code null}
     */
    public void insert(long sourceNoteId, String targetTitle, Long targetNoteId) {
        jdbc.update("INSERT INTO link (source_note_id, target_title, target_note_id) VALUES (?, ?, ?)",
                sourceNoteId, targetTitle, targetNoteId);
    }

    /**
     * 查询某篇笔记的全部出链目标标题，供编辑态展示或与新一轮解析结果比对。
     *
     * @param sourceNoteId 来源笔记 ID
     * @return 目标标题列表，顺序不做保证
     */
    public List<String> targetTitles(long sourceNoteId) {
        return jdbc.queryForList("SELECT target_title FROM link WHERE source_note_id = ?",
                String.class, sourceNoteId);
    }

    /**
     * 查询公开关系图谱的边：仅保留来源与目标都公开可见、且已解析到具体笔记的引用。
     *
     * <p>SQL 同时校验来源与目标的发布状态与软删标记，避免索引残留或历史记录把草稿、
     * 已删除笔记暴露到公开图谱。相同来源/目标的多条引用合并为一条并统计 {@code weight}，
     * 自引用在数据库层直接排除。</p>
     *
     * @return 按来源、目标排序的有向关系列表
     */
    public List<GraphLink> listPublishedGraphLinks() {
        String sql = """
                SELECT src.slug AS source, dst.slug AS target, COUNT(*) AS weight
                FROM link l
                JOIN note src ON src.id = l.source_note_id
                JOIN note dst ON dst.id = l.target_note_id
                WHERE src.publish = 1 AND src.deleted_at IS NULL
                  AND dst.publish = 1 AND dst.deleted_at IS NULL
                  AND src.id <> dst.id
                GROUP BY src.slug, dst.slug
                ORDER BY src.slug, dst.slug
                """;
        return jdbc.query(sql, (rs, rowNum) -> new GraphLink(
                rs.getString("source"),
                rs.getString("target"),
                rs.getInt("weight")));
    }
}