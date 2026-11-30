package com.huynqb.laundrylocker.payment.repository;

import com.huynqb.laundrylocker.payment.model.PaymentRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface PaymentRepository extends JpaRepository<PaymentRecord, Long>, JpaSpecificationExecutor<PaymentRecord> {

    List<PaymentRecord> findByOrderId(Long orderId);

    List<PaymentRecord> findByUserIdOrderByCreatedAtDesc(Long userId);

    Optional<PaymentRecord> findByReferenceId(String referenceId);

    /// Giao dịch đã ghi nhận theo mã giao dịch ngân hàng (chống webhook SePay gửi lại).
    Optional<PaymentRecord> findFirstByReferenceTransactionId(String referenceTransactionId);

    /// Khoá PostgreSQL theo mã giao dịch ngân hàng, giữ tới hết transaction đang chạy: các bản webhook của
    /// cùng một giao dịch đến cùng lúc được xử lý lần lượt, bản sau thấy bản trước đã ghi.
    @Query(nativeQuery = true, value = "SELECT CAST(pg_advisory_xact_lock(hashtextextended(:txn, 0)) AS text)")
    String lockBankTransaction(@Param("txn") String bankTransactionId);

    List<PaymentRecord> findByContentContaining(String content);

    List<PaymentRecord> findByOrderIdIn(Collection<Long> orderIds);

}
