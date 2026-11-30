package com.huynqb.laundrylocker.iot.repository;

import com.huynqb.laundrylocker.iot.model.AccessAttempt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;

public interface AccessAttemptRepository extends JpaRepository<AccessAttempt, Long> {

    /// Đếm một lần nhập sai của ô và đặt hạn khoá khi đủ số lần, trong MỘT câu lệnh: các lần nhập cùng lúc
    /// không ghi đè số đếm của nhau. Trả về số lần sai sau khi đếm.
    @Transactional
    @Query(nativeQuery = true, value = """
            INSERT INTO {h-schema}access_attempts AS a (box_id, failed_count, locked_until, updated_at)
            VALUES (:boxId, 1, CASE WHEN 1 >= :maxAttempts THEN CAST(:lockUntil AS timestamp) END, CAST(:now AS timestamp))
            ON CONFLICT (box_id) DO UPDATE SET
                failed_count = a.failed_count + 1,
                locked_until = CASE WHEN a.failed_count + 1 >= :maxAttempts
                                    THEN CAST(:lockUntil AS timestamp) ELSE a.locked_until END,
                updated_at = CAST(:now AS timestamp)
            RETURNING failed_count
            """)
    Integer countFailure(@Param("boxId") Long boxId, @Param("maxAttempts") int maxAttempts,
                         @Param("lockUntil") LocalDateTime lockUntil, @Param("now") LocalDateTime now);

    /// Xoá bộ đếm sau khi nhập đúng, trừ khi ô vừa bị khoá bởi các lần nhập cùng lúc.
    @Transactional
    @Modifying
    @Query("delete from AccessAttempt a where a.boxId = :boxId and (a.lockedUntil is null or a.lockedUntil <= :now)")
    int clearUnlessLocked(@Param("boxId") Long boxId, @Param("now") LocalDateTime now);
}
