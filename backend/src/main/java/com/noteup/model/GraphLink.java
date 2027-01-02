package com.noteup.model;

/**
 * 关系图谱中的一条有向引用关系。
 *
 * <p>{@code source} 与 {@code target} 都是公开笔记的 slug，{@code weight} 表示来源笔记
 * 在正文中引用目标笔记的次数。自引用、指向草稿/已删除笔记的链接不会出现在图谱中。</p>
 *
 * @param source 来源笔记 slug
 * @param target 目标笔记 slug
 * @param weight 引用次数（同一对来源/目标去重后的计数）
 */
public record GraphLink(String source, String target, int weight) {
}
