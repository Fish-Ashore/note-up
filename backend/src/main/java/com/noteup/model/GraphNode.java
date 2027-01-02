package com.noteup.model;

import java.util.List;

/**
 * 关系图谱中的笔记节点。
 *
 * <p>只暴露绘制图谱和侧栏详情所需的轻量字段，不包含正文 HTML/原始 Markdown。
 * {@code slug} 同时作为节点标识与前端跳转地址；链接的 {@code source}/{@code target}
 * 也使用 slug，便于前端直接与节点对应。</p>
 *
 * @param slug     笔记唯一标识（对外 URL 与节点 id）
 * @param title    标题
 * @param category 分类，可为 {@code null}
 * @param tags     标签列表
 * @param degree   无向关联数（去重后的相邻笔记数量）
 * @param inDegree 被其他公开笔记引用的数量（按目标去重）
 * @param outDegree 引用其他公开笔记的数量（按目标去重）
 */
public record GraphNode(
        String slug,
        String title,
        String category,
        List<String> tags,
        int degree,
        int inDegree,
        int outDegree
) {
}
