package com.myflow.service;

import com.myflow.vo.PageVO;
import com.myflow.vo.ProjectMemoryVO;

public interface IProjectMemoryService {
    ProjectMemoryVO propose(String repoUrl, String content, String sourceRef);

    ProjectMemoryVO approve(String id, String key);

    ProjectMemoryVO revoke(String id, String key);

    ProjectMemoryVO get(String id);

    PageVO<ProjectMemoryVO> list(int limit, int offset);

    ProjectMemoryVO.Search search(String repoUrl, String query, int limit);
}
