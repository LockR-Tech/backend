package com.huynqb.laundrylocker.order.repository;

import com.huynqb.laundrylocker.order.model.DroneFlightTrackPoint;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DroneFlightTrackPointRepository extends JpaRepository<DroneFlightTrackPoint, Long> {

    /// Cũ → mới, hai điểm cùng thời điểm theo thứ tự ghi.
    List<DroneFlightTrackPoint> findByOrderIdOrderByRecordedAtAscIdAsc(Long orderId);

    /// F1-G30 — điểm đo mới nhất của đơn ở các chặng {@code stages} (bộ quét drone dừng bất thường).
    Optional<DroneFlightTrackPoint> findFirstByOrderIdAndSourceAndStageInOrderByRecordedAtDescIdDesc(
            Long orderId, String source, Collection<String> stages);

    /// F1-G30 — các điểm đo từ {@code since}, cũ → mới.
    List<DroneFlightTrackPoint> findByOrderIdAndSourceAndStageInAndRecordedAtGreaterThanEqualOrderByRecordedAtAscIdAsc(
            Long orderId, String source, Collection<String> stages, LocalDateTime since);
}
