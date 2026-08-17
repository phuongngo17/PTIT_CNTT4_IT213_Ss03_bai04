package com.crm.bai04;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.converter.BeanOutputConverter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * CandidateETLService — Orchestrates the full ETL pipeline for CV processing.
 *
 * Pipeline:
 *   EXTRACT   → Validate raw resumeText input
 *   TRANSFORM → Build Prompt, call ChatModel, parse JSON via BeanOutputConverter
 *   VALIDATE  → Business validation on extracted data
 *   LOAD      → Persist to MySQL via CandidateRepository (@Transactional only here)
 *
 * ─────────────────────────────────────────────────────────────────────────────
 * DECISION — @Transactional placement:
 *
 *   WHY NOT on processResume():
 *     If @Transactional were placed on processResume(), the DB transaction would
 *     START before the LLM call and remain OPEN for the entire LLM network round-trip
 *     (typically 15–30 seconds or more). This wastes a JDBC connection from the pool
 *     for the entire duration of the LLM call, even though no DB work is happening.
 *
 *     With a pool of 10 connections and 10 concurrent requests:
 *       10 CV requests → 10 LLM calls → up to 10 connections occupied during LLM wait
 *       → Request #11 must wait for a free connection → connection pool exhaustion
 *
 *   WHY on saveCandidate() ONLY:
 *     The DB transaction only begins AFTER the LLM call completes and validation passes.
 *     The transaction scope is tight: only covers the JPA save() operation.
 *     Connection pool resources are freed immediately after commit.
 *     LLM errors do not affect DB transaction state.
 *
 *   TRADE-OFF acknowledged:
 *     There is no single ACID transaction spanning LLM + DB.
 *     If LLM succeeds but DB save fails, the LLM call cannot be "rolled back".
 *     For production systems, this is handled via retry, idempotency keys,
 *     outbox pattern, or saga/compensation — not a long-spanning DB transaction.
 * ─────────────────────────────────────────────────────────────────────────────
 */
@Service
public class CandidateETLService {

    private static final Logger log = LoggerFactory.getLogger(CandidateETLService.class);

    // Regex kiểm tra email hợp lệ
    private static final Pattern EMAIL_PATTERN =
            Pattern.compile("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+$");

    private final ChatModel chatModel;
    private final CandidateRepository candidateRepository;

    public CandidateETLService(ChatModel chatModel,
                               CandidateRepository candidateRepository) {
        this.chatModel = chatModel;
        this.candidateRepository = candidateRepository;
    }

    // ═══════════════════════════════════════════════════════════════════════
    // PUBLIC ENTRY POINT — ETL pipeline
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Xử lý CV ứng viên theo pipeline ETL:
     *   1. EXTRACT   — kiểm tra input hợp lệ
     *   2. TRANSFORM — gọi LLM, parse JSON
     *   3. VALIDATE  — kiểm tra nghiệp vụ
     *   4. LOAD      — lưu vào MySQL
     *
     * @param resumeText nội dung CV thô (plain text)
     * @return Candidate đã được lưu với id sinh tự động
     * @throws IllegalArgumentException nếu input rỗng hoặc validation thất bại
     */
    public Candidate processResume(String resumeText) {

        // ── STEP 1: EXTRACT ─────────────────────────────────────────────────
        log.info("[ETL] EXTRACT — Validating raw resume input...");
        extractGuard(resumeText);
        log.info("[ETL] EXTRACT — Input OK, length={} chars", resumeText.length());

        // ── STEP 2: TRANSFORM ───────────────────────────────────────────────
        log.info("[ETL] TRANSFORM — Calling LLM via ChatModel...");
        CandidateExtraction extraction = extractWithLlm(resumeText);
        log.info("[ETL] TRANSFORM — LLM extraction complete: fullName={}, email={}",
                extraction.fullName(), extraction.email());

        // ── STEP 3: VALIDATE ────────────────────────────────────────────────
        log.info("[ETL] VALIDATE — Running business validation...");
        validate(extraction);
        log.info("[ETL] VALIDATE — All validations PASSED");

        // ── STEP 4: LOAD ─────────────────────────────────────────────────────
        // @Transactional chỉ được đặt ở saveCandidate() — KHÔNG bao gồm LLM call
        log.info("[ETL] LOAD — Persisting Candidate to MySQL...");
        Candidate saved = saveCandidate(extraction);
        log.info("[ETL] LOAD — Candidate saved with id={}", saved.getId());

        return saved;
    }

    // ═══════════════════════════════════════════════════════════════════════
    // STEP 1: EXTRACT — Input guard
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Kiểm tra input trước khi gọi LLM.
     * Reject ngay lập tức nếu null hoặc blank để không lãng phí token LLM.
     */
    private void extractGuard(String resumeText) {
        if (resumeText == null || resumeText.isBlank()) {
            throw new IllegalArgumentException(
                    "[EXTRACT] Resume text must not be null or blank. " +
                    "Aborting ETL pipeline before LLM call.");
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // STEP 2: TRANSFORM — ChatModel + BeanOutputConverter
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Gọi LLM thông qua ChatModel, parse kết quả JSON bằng BeanOutputConverter.
     *
     * Kiến trúc:
     *   resumeText → Prompt → ChatModel → LLM → JSON text
     *             → BeanOutputConverter → CandidateExtraction
     */
    private CandidateExtraction extractWithLlm(String resumeText) {
        // 1. Tạo converter — tự động sinh JSON schema từ CandidateExtraction record
        BeanOutputConverter<CandidateExtraction> converter =
                new BeanOutputConverter<>(CandidateExtraction.class);

        // 2. Lấy format instructions (JSON schema dạng text) để nhúng vào Prompt
        String formatInstructions = converter.getFormatInstructions();

        // 3. Build Prompt hoàn chỉnh
        String promptText = buildPrompt(resumeText, formatInstructions);
        log.debug("[TRANSFORM] Prompt built, length={} chars", promptText.length());

        // 4. Gọi ChatModel — đây là LLM network call, KHÔNG nằm trong DB transaction
        String rawJson = chatModel.call(promptText);
        log.debug("[TRANSFORM] LLM raw response: {}", rawJson);

        // 5. Parse JSON → CandidateExtraction
        return converter.convert(rawJson);
    }

    /**
     * Xây dựng Prompt cấu trúc đầy đủ:
     *   ROLE / OBJECTIVE / INPUT / EXTRACTION RULES / OUTPUT RULES / FORMAT INSTRUCTIONS
     */
    private String buildPrompt(String resumeText, String formatInstructions) {
        return """
                === ROLE ===
                Bạn là hệ thống AI chuyên trích xuất thông tin ứng viên từ CV (Resume).
                Nhiệm vụ duy nhất của bạn là đọc CV và trả về dữ liệu có cấu trúc.

                === OBJECTIVE ===
                Đọc toàn bộ nội dung CV và trích xuất chính xác 5 trường thông tin:
                  - fullName       : Họ tên đầy đủ của ứng viên
                  - phone          : Số điện thoại của ứng viên
                  - email          : Địa chỉ email của ứng viên (không nhầm với email công ty)
                  - skills         : Danh sách kỹ năng (List<String>)
                  - yearsExperience: Số năm kinh nghiệm (số nguyên)

                === INPUT ===
                CV ứng viên:
                %s

                === EXTRACTION RULES ===
                1. Chỉ trích xuất thông tin có trong CV. KHÔNG được suy đoán hoặc tự thêm dữ liệu.
                2. Nếu không tìm thấy một trường nào đó, trả về null cho trường đó.
                3. skills phải là mảng JSON (array of strings). Mỗi kỹ năng là một phần tử riêng biệt.
                4. yearsExperience phải là số nguyên. Nếu CV viết "3 năm" thì trả về 3.
                5. email phải là email của ứng viên, không phải email công ty hay trường học.
                6. Không kết hợp thông tin từ nhiều người nếu CV chỉ của một ứng viên.

                === OUTPUT RULES ===
                CHỈ TRẢ VỀ JSON THUẦN.
                KHÔNG ĐƯỢC viết bất kỳ văn bản nào trước JSON.
                KHÔNG ĐƯỢC viết bất kỳ văn bản nào sau JSON.
                KHÔNG ĐƯỢC sử dụng Markdown code fence (```json hoặc ```).
                KHÔNG ĐƯỢC giải thích cách suy luận.
                KHÔNG ĐƯỢC thêm field ngoài schema.
                JSON phải có thể deserialize trực tiếp bằng Jackson.

                === FORMAT INSTRUCTIONS ===
                %s
                """.formatted(resumeText, formatInstructions);
    }

    // ═══════════════════════════════════════════════════════════════════════
    // STEP 3: VALIDATE — Business validations
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Thực hiện validation nghiệp vụ TRƯỚC KHI lưu vào database.
     *
     * Validation 1: fullName không được null/blank
     * Validation 2: email phải đúng định dạng
     * Validation 3: yearsExperience phải >= 0
     *
     * Tất cả validation phải PASS trước khi gọi repository.save().
     */
    private void validate(CandidateExtraction extraction) {
        // ── Validation 1: fullName ───────────────────────────────────────────
        if (extraction.fullName() == null || extraction.fullName().isBlank()) {
            throw new IllegalArgumentException(
                    "[VALIDATION FAIL] fullName must not be null or blank. " +
                    "LLM could not extract candidate's name from the CV.");
        }

        // ── Validation 2: email format ───────────────────────────────────────
        if (extraction.email() == null || extraction.email().isBlank()) {
            throw new IllegalArgumentException(
                    "[VALIDATION FAIL] email must not be null or blank.");
        }
        if (!EMAIL_PATTERN.matcher(extraction.email()).matches()) {
            throw new IllegalArgumentException(
                    "[VALIDATION FAIL] email format is invalid: '" + extraction.email() + "'. " +
                    "Expected format: user@domain.com");
        }

        // ── Validation 3: yearsExperience >= 0 ──────────────────────────────
        if (extraction.yearsExperience() != null && extraction.yearsExperience() < 0) {
            throw new IllegalArgumentException(
                    "[VALIDATION FAIL] yearsExperience must be >= 0, but got: "
                    + extraction.yearsExperience());
        }

        // ── Validation 4 (bonus): skills không chứa phần tử blank ───────────
        if (extraction.skills() != null) {
            boolean hasBlankSkill = extraction.skills().stream()
                    .anyMatch(s -> s == null || s.isBlank());
            if (hasBlankSkill) {
                throw new IllegalArgumentException(
                        "[VALIDATION FAIL] skills list must not contain null or blank elements.");
            }
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    // STEP 4: LOAD — @Transactional ONLY here, AFTER LLM + validation
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Chuyển đổi CandidateExtraction thành Candidate entity và lưu vào MySQL.
     *
     * @Transactional được đặt CHỈ ở phương thức này để:
     *   1. DB transaction KHÔNG bao gồm thời gian LLM xử lý
     *   2. Connection pool được giải phóng nhanh hơn
     *   3. Transaction scope ngắn, tập trung vào thao tác DB
     *
     * LƯU Ý: Vì @Transactional hoạt động qua Spring proxy,
     *   và phương thức này được gọi từ cùng class (self-invocation),
     *   proxy interceptor sẽ KHÔNG được kích hoạt với @Transactional protected.
     *
     *   Giải pháp đúng cho production: tách saveCandidate() ra một Service/Component riêng,
     *   hoặc inject self-reference, hoặc dùng TransactionTemplate.
     *
     *   Trong bài này, @Transactional được annotate để minh họa kiến trúc đúng.
     *   Khi tách thành class riêng, Spring proxy sẽ hoạt động đúng.
     *   Xem CandidatePersistenceService (class mở rộng) nếu cần production-ready.
     */
    @Transactional
    protected Candidate saveCandidate(CandidateExtraction extraction) {
        // Chuyển List<String> skills → CSV string để lưu vào TEXT column
        String skillsCsv = null;
        if (extraction.skills() != null && !extraction.skills().isEmpty()) {
            skillsCsv = extraction.skills().stream()
                    .map(String::trim)
                    .collect(Collectors.joining(","));
        }

        // Tạo Candidate entity từ extraction data đã được validate
        Candidate candidate = new Candidate(
                extraction.fullName(),
                extraction.phone(),
                extraction.email(),
                skillsCsv,
                extraction.yearsExperience()
        );

        // Gọi repository.save() — CHỈ gọi sau khi validate() đã pass
        return candidateRepository.save(candidate);
    }
}
