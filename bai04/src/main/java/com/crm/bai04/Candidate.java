package com.crm.bai04;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/**
 * JPA Entity ánh xạ tới bảng `candidates` trong MySQL.
 *
 * Lưu ý thiết kế `skills`:
 *   - MySQL không hỗ trợ kiểu Java List<String> trực tiếp.
 *   - Lựa chọn: lưu dưới dạng TEXT, phân cách bởi dấu phẩy (CSV).
 *     Ví dụ: "Java,Spring Boot,MySQL"
 *   - Lý do chọn TEXT + CSV thay vì JSON column:
 *       * Đơn giản, không cần cài thêm converter phức tạp.
 *       * MySQL TEXT được hỗ trợ sẵn bởi Hibernate.
 *       * Đủ dùng cho bài toán hiển thị và tìm kiếm cơ bản.
 *   - CandidateETLService chịu trách nhiệm chuyển đổi
 *     List<String> ↔ String khi đọc/ghi entity.
 *   - Nếu cần query phức tạp theo từng skill riêng lẻ trong tương lai,
 *     có thể chuyển sang bảng `candidate_skills` riêng.
 *
 * Constraints nghiệp vụ:
 *   - fullName: NOT NULL
 *   - email: NOT NULL, UNIQUE
 *   - yearsExperience: kiểm tra >= 0 ở tầng Service (không thể dùng CHECK constraint
 *     trong @Column của JPA một cách portable, nên validate ở Service)
 */
@Entity
@Table(name = "candidates")
public class Candidate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "id")
    private Long id;

    @Column(name = "full_name", nullable = false, length = 255)
    private String fullName;

    @Column(name = "phone", length = 20)
    private String phone;

    @Column(name = "email", nullable = false, unique = true, length = 255)
    private String email;

    /**
     * Lưu skills dạng CSV: "Java,Spring Boot,MySQL,REST API"
     * Service layer chịu trách nhiệm join/split.
     */
    @Column(name = "skills", columnDefinition = "TEXT")
    private String skills;

    @Column(name = "years_experience")
    private Integer yearsExperience;

    // ── Constructor mặc định bắt buộc cho JPA ────────────────────────────────
    protected Candidate() {}

    // ── Constructor tiện dụng cho Service layer ──────────────────────────────
    public Candidate(String fullName,
                     String phone,
                     String email,
                     String skills,
                     Integer yearsExperience) {
        this.fullName = fullName;
        this.phone = phone;
        this.email = email;
        this.skills = skills;
        this.yearsExperience = yearsExperience;
    }

    // ── Getters ───────────────────────────────────────────────────────────────
    public Long getId() { return id; }

    public String getFullName() { return fullName; }

    public String getPhone() { return phone; }

    public String getEmail() { return email; }

    public String getSkills() { return skills; }

    public Integer getYearsExperience() { return yearsExperience; }

    // ── Setters ───────────────────────────────────────────────────────────────
    public void setId(Long id) { this.id = id; }

    public void setFullName(String fullName) { this.fullName = fullName; }

    public void setPhone(String phone) { this.phone = phone; }

    public void setEmail(String email) { this.email = email; }

    public void setSkills(String skills) { this.skills = skills; }

    public void setYearsExperience(Integer yearsExperience) {
        this.yearsExperience = yearsExperience;
    }

    @Override
    public String toString() {
        return "Candidate{" +
                "id=" + id +
                ", fullName='" + fullName + '\'' +
                ", phone='" + phone + '\'' +
                ", email='" + email + '\'' +
                ", skills='" + skills + '\'' +
                ", yearsExperience=" + yearsExperience +
                '}';
    }
}
