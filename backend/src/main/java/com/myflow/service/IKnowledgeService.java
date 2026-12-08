package com.myflow.service;

import com.myflow.dto.KnowledgeImportDTO;
import com.myflow.vo.*;

import java.util.UUID;

public interface IKnowledgeService {
    KnowledgeDocumentVO importDocument(KnowledgeImportDTO request);

    KnowledgeDocumentVO getDocument(UUID id);

    KnowledgeDocumentVO activateVersion(UUID id);

    PageVO<KnowledgeDocumentVO> queryPage(int limit, int offset);

    KnowledgeSearchVO search(String query, int limit);

    KnowledgeSearchVO search(String query, int limit, String repoUrl);
}
