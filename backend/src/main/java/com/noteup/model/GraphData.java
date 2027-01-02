package com.noteup.model;

import java.util.List;

/**
 * 公开关系图谱数据：节点为全部已发布且未删除的笔记，边为它们之间已解析的 wiki 链接。
 *
 * @param nodes 笔记节点列表
 * @param links 有向引用关系列表
 */
public record GraphData(List<GraphNode> nodes, List<GraphLink> links) {
}
