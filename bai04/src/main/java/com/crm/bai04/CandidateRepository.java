package com.crm.bai04;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

/**
 * Spring Data JPA Repository cho Candidate Entity.
 *
 * JpaRepository<Candidate, Long> cung cấp sẵn:
 *   - save(Candidate entity)
 *   - findById(Long id)
 *   - findAll()
 *   - deleteById(Long id)
 *   - count()
 *   ... và nhiều phương thức CRUD khác.
 *
 * Không cần thêm method tùy chỉnh ở giai đoạn này vì bài toán
 * chỉ yêu cầu LOAD (save) trong pipeline ETL.
 */
@Repository
public interface CandidateRepository extends JpaRepository<Candidate, Long> {
}
