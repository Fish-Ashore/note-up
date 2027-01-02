package com.noteup.service;

import com.noteup.model.GraphData;
import com.noteup.model.GraphLink;
import com.noteup.model.GraphNode;
import com.noteup.repo.LinkRepository;
import com.noteup.repo.NoteRepository;
import com.noteup.repo.TagRepository;
import org.springframework.stereotype.Service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 公开关系图谱查询服务。
 *
 * <p>图谱完全由已落库的笔记与双链表派生，不在请求时解析源文件：节点只包含公开笔记，
 * 边只包含两端都公开且已解析的引用，因此草稿标题与删除记录不会泄漏到图谱中。</p>
 *
 * <p>节点展示的 {@code degree} 按无向相邻笔记去重计算，{@code inDegree}/{@code outDegree}
 * 分别统计入向与出向的去重目标数；重复引用同一篇笔记只增加边的 {@code weight}，不会放大节点尺寸。</p>
 */
@Service
public class GraphService {

    private final NoteRepository noteRepository;
    private final TagRepository tagRepository;
    private final LinkRepository linkRepository;

    /**
     * 构造图谱服务。
     *
     * @param noteRepository 公开节点查询
     * @param tagRepository  节点标签查询
     * @param linkRepository 公开边查询
     */
    public GraphService(NoteRepository noteRepository, TagRepository tagRepository, LinkRepository linkRepository) {
        this.noteRepository = noteRepository;
        this.tagRepository = tagRepository;
        this.linkRepository = linkRepository;
    }

    /**
     * 读取当前公开关系图谱。
     *
     * @return 全部公开节点及其已解析引用边
     */
    public GraphData graph() {
        List<GraphLink> links = linkRepository.listPublishedGraphLinks();

        Map<String, Set<String>> neighbors = new HashMap<>();
        Map<String, Set<String>> outgoing = new HashMap<>();
        Map<String, Set<String>> incoming = new HashMap<>();
        for (GraphLink link : links) {
            neighbors.computeIfAbsent(link.source(), key -> new HashSet<>()).add(link.target());
            neighbors.computeIfAbsent(link.target(), key -> new HashSet<>()).add(link.source());
            outgoing.computeIfAbsent(link.source(), key -> new HashSet<>()).add(link.target());
            incoming.computeIfAbsent(link.target(), key -> new HashSet<>()).add(link.source());
        }

        List<GraphNode> nodes = noteRepository.listPublishedBrief().stream()
                .map(note -> new GraphNode(
                        note.slug(),
                        note.title(),
                        note.category(),
                        tagRepository.listForNote(note.id()),
                        neighbors.getOrDefault(note.slug(), Set.of()).size(),
                        incoming.getOrDefault(note.slug(), Set.of()).size(),
                        outgoing.getOrDefault(note.slug(), Set.of()).size()))
                .toList();
        return new GraphData(nodes, links);
    }
}
