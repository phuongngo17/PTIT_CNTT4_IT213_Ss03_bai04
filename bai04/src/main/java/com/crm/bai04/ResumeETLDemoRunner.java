package com.crm.bai04;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

/**
 * Demo runner — chạy khi ứng dụng khởi động.
 * Sử dụng CV mẫu của đề bài để minh họa toàn bộ ETL pipeline.
 */
@Component
public class ResumeETLDemoRunner implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(ResumeETLDemoRunner.class);

    private final CandidateETLService etlService;

    public ResumeETLDemoRunner(CandidateETLService etlService) {
        this.etlService = etlService;
    }

    /**
     * CV mẫu theo đề bài Bài 4.
     */
    private static final String SAMPLE_RESUME = """
            Nguyễn Văn An
            Email: nguyenvanan@gmail.com
            Phone: 0912345678

            Backend Java Developer với 3 năm kinh nghiệm.

            Skills:
            Java, Spring Boot, Spring AI, MySQL, REST API
            """;

    @Override
    public void run(String... args) {
        System.out.println("═══════════════════════════════════════════════════════════════");
        System.out.println("  BÀI 4: Module ETL Resume Parser — Rikkei Academy HR");
        System.out.println("═══════════════════════════════════════════════════════════════");
        System.out.println();
        System.out.println("── CV đầu vào ─────────────────────────────────────────────────");
        System.out.println(SAMPLE_RESUME);
        System.out.println("── Bắt đầu ETL pipeline... ────────────────────────────────────");

        try {
            Candidate result = etlService.processResume(SAMPLE_RESUME);

            System.out.println();
            System.out.println("── Kết quả lưu vào MySQL ──────────────────────────────────────");
            System.out.printf("  id             : %d%n", result.getId());
            System.out.printf("  fullName       : %s%n", result.getFullName());
            System.out.printf("  phone          : %s%n", result.getPhone());
            System.out.printf("  email          : %s%n", result.getEmail());
            System.out.printf("  skills         : %s%n", result.getSkills());
            System.out.printf("  yearsExperience: %d%n", result.getYearsExperience());
            System.out.println();
            System.out.println("  ✅ ETL PIPELINE COMPLETED SUCCESSFULLY");

        } catch (IllegalArgumentException e) {
            System.out.println();
            System.out.println("  ❌ VALIDATION FAILED: " + e.getMessage());
            log.error("ETL pipeline failed", e);
        } catch (Exception e) {
            System.out.println();
            System.out.println("  ❌ ETL ERROR: " + e.getMessage());
            log.error("Unexpected ETL error", e);
        }

        System.out.println("═══════════════════════════════════════════════════════════════");
    }
}
