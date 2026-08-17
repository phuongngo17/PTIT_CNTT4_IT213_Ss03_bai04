package com.crm.bai04;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.stream.Collectors;

/**
 * [PHẦN MỞ RỘNG — Production-ready]
 *
 * Tách riêng phần LOAD (@Transactional save) ra một Spring Bean độc lập
 * để Spring proxy @Transactional hoạt động đúng khi được gọi từ CandidateETLService.
 *
 * Lý do cần tách:
 *   - Spring @Transactional hoạt động qua AOP Proxy.
 *   - Khi một method gọi method khác TRONG CÙNG CLASS (self-invocation),
 *     proxy KHÔNG được kích hoạt → @Transactional trên saveCandidate() protected
 *     trong cùng class sẽ bị BỎ QUA.
 *   - Giải pháp chuẩn: tách phương thức @Transactional sang một Spring Bean khác.
 *   - CandidateETLService inject CandidatePersistenceService để gọi save(),
 *     lúc này Spring proxy sẽ intercept đúng và transaction sẽ được tạo.
 *
 * Kiến trúc cuối cùng:
 *   CandidateETLService.processResume()
 *      │ (LLM call — KHÔNG trong transaction)
 *      │ (validation — KHÔNG trong transaction)
 *      └─► CandidatePersistenceService.save()  ← @Transactional HOẠT ĐỘNG đúng
 *                │
 *                └─► candidateRepository.save() ← trong transaction DB
 *                        │
 *                        └─► MySQL
 */
@Service
public class CandidatePersistenceService {

    private static final Logger log = LoggerFactory.getLogger(CandidatePersistenceService.class);

    private final CandidateRepository candidateRepository;

    public CandidatePersistenceService(CandidateRepository candidateRepository) {
        this.candidateRepository = candidateRepository;
    }

    /**
     * Lưu CandidateExtraction đã được validate vào MySQL trong một DB transaction ngắn.
     *
     * Transaction chỉ tồn tại trong phạm vi phương thức này:
     *   BEGIN TRANSACTION
     *       Candidate entity = build from extraction
     *       candidateRepository.save(candidate)   ← INSERT INTO candidates
     *   COMMIT  (hoặc ROLLBACK nếu có exception)
     *
     * LLM call đã hoàn thành TRƯỚC KHI phương thức này được gọi.
     * Connection pool chỉ bị chiếm dụng trong thời gian INSERT, không phải LLM wait time.
     *
     * @param extraction CandidateExtraction đã qua validation
     * @return Candidate entity đã được persist với id sinh tự động
     */
    @Transactional
    public Candidate save(CandidateExtraction extraction) {
        log.info("[LOAD] @Transactional BEGIN — saving candidate: {}", extraction.email());

        // Chuyển đổi List<String> skills → CSV string để lưu vào TEXT column
        String skillsCsv = null;
        if (extraction.skills() != null && !extraction.skills().isEmpty()) {
            skillsCsv = extraction.skills().stream()
                    .map(String::trim)
                    .collect(Collectors.joining(","));
        }

        // Tạo entity từ dữ liệu đã được validate
        Candidate candidate = new Candidate(
                extraction.fullName(),
                extraction.phone(),
                extraction.email(),
                skillsCsv,
                extraction.yearsExperience()
        );

        // INSERT vào MySQL — đây là thao tác DB duy nhất trong transaction này
        Candidate saved = candidateRepository.save(candidate);
        log.info("[LOAD] @Transactional COMMIT — Candidate persisted with id={}", saved.getId());

        return saved;
    }
}
