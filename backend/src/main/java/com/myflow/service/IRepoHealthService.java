package com.myflow.service;

import com.myflow.vo.PageVO;
import com.myflow.vo.RepoHealthVO;

import java.util.UUID;

public interface IRepoHealthService {
    RepoHealthVO create(String repoUrl);

    RepoHealthVO get(UUID id);

    PageVO<RepoHealthVO> list(int limit, int offset);
}
