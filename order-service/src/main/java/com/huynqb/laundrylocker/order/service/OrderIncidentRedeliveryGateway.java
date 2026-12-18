package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.dto.NotificationRequest;
import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.order.client.LockerLookupClient;
import com.huynqb.laundrylocker.order.client.NotificationClient;
import com.huynqb.laundrylocker.order.client.UserClient;
import com.huynqb.laundrylocker.order.dto.admin.LockerInfo;
import com.huynqb.laundrylocker.order.model.DroneParcelIncident;
import com.huynqb.laundrylocker.order.model.DroneRecoveryOffer;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.model.OrderStatusHistory;
import com.huynqb.laundrylocker.order.repository.DroneParcelIncidentRepository;
import com.huynqb.laundrylocker.order.repository.DroneRecoveryOfferRepository;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.repository.OrderStatusHistoryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

@Slf4j
@Service
@Primary
@RequiredArgsConstructor
public class OrderIncidentRedeliveryGateway implements IncidentRedeliveryGateway {

    private final LockerOrderRepository orderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final DroneParcelIncidentRepository incidentRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DroneSourceLockerSelector sourceLockerSelector;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private LockerLookupClient lockerLookupClient;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private UserClient userClient;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private DroneRecoveryOfferRepository offerRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private NotificationClient notificationClient;

    @Override
    @Transactional
    public Submission createAttempt(Long incidentId, Long originalOrderId, Long customerUserId, String idempotencyKey) {
        // Không bắt lỗi ở đây: hàm chạy chung transaction với bước khách đồng ý phương án. Nuốt lỗi giữa chừng
        // thì hoặc commit dở (đơn mới đã lưu, đơn cũ chưa đóng), hoặc transaction đã bị đánh rollback-only và
        // caller nổ UnexpectedRollbackException. Để lỗi đi lên ⇒ cả bước đồng ý rollback, khách thử lại được.
        LockerOrder oldOrder = orderRepository.findById(originalOrderId).orElse(null);
        if (oldOrder == null) {
            return new Submission(false, false, null, "Không tìm thấy đơn hàng gốc để giao lại");
        }
        DroneParcelIncident incident = incidentRepository.findById(incidentId).orElse(null);
        String incidentCode = incident != null ? incident.getIncidentCode() : ("DPI-" + incidentId);
        // Đã có đơn giao lại (gọi lặp) ⇒ trả lại đơn đó, không tạo đơn thứ hai cho cùng một kiện.
        if (incident != null && incident.getRedeliveryOrderId() != null) {
            return new Submission(true, true, incident.getRedeliveryOrderId(),
                    "Đơn giao lại cho sự cố " + incidentCode + " đã được tạo trước đó");
        }

        // Sinh mã đơn giao lại mới
        String randomPart = Long.toString(ThreadLocalRandom.current().nextLong(2_176_782_336L), 36).toUpperCase();
        String newOrderCode = "ORD-" + LocalDate.now().toString().replace("-", "") + "-" + randomPart;

        // Tạo đơn mới kế thừa dữ liệu từ đơn cũ
        LockerOrder newOrder = new LockerOrder();
        newOrder.setOrderCode(newOrderCode);
        newOrder.setUserId(oldOrder.getUserId());
        newOrder.setSenderName(oldOrder.getSenderName());
        newOrder.setSenderPhone(oldOrder.getSenderPhone());
        newOrder.setSenderEmail(oldOrder.getSenderEmail());
        newOrder.setReceiverName(oldOrder.getReceiverName());
        newOrder.setReceiverPhone(oldOrder.getReceiverPhone());
        newOrder.setReceiverEmail(oldOrder.getReceiverEmail());
        newOrder.setReceiverId(oldOrder.getReceiverId());
        newOrder.setReceiverUserId(oldOrder.getReceiverUserId());
        newOrder.setDelegateName(oldOrder.getDelegateName());
        newOrder.setDelegatePhone(oldOrder.getDelegatePhone());
        newOrder.setDelegateNote(oldOrder.getDelegateNote());

        // Tuyến bay xuất phát từ nơi đang giữ kiện: tủ KTV bàn giao kiện về (recoveryLockerId) nếu tủ đó là trạm
        // bay (kể cả khi trùng trạm gửi ban đầu), hoặc giữ trạm bay cũ nếu kiện đang nằm ở Kho.
        Long hubLockerId = incident != null ? incident.getRecoveryLockerId() : null;
        boolean atRecoveryStation = hubLockerId != null
                && sourceLockerSelector != null && sourceLockerSelector.isDroneStation(hubLockerId);
        boolean launchFromHub = atRecoveryStation && !hubLockerId.equals(oldOrder.getSourceLockerId());
        Long sourceLockerId = launchFromHub ? hubLockerId : oldOrder.getSourceLockerId();
        newOrder.setSourceLockerId(sourceLockerId);
        newOrder.setLockerId(oldOrder.getDestinationLockerId());
        newOrder.setDestinationLockerId(oldOrder.getDestinationLockerId());

        // Nếu kiện đang được khoá trong ô tủ ở trạm (recoveryBoxId) tại chính trạm xuất phát, chuyển ô & PIN
        // đó sang làm ô gửi của đơn giao lại: KTV drone dùng PIN hoặc mở ô từ app để lấy hàng nạp lên drone,
        // confirmLoading sẽ tự nhả ô.
        Long custodyBoxId = incident != null && atRecoveryStation && Objects.equals(sourceLockerId, hubLockerId)
                ? incident.getRecoveryBoxId()
                : null;
        if (custodyBoxId != null) {
            newOrder.setSourceBoxId(custodyBoxId);
            newOrder.setSendBoxId(custodyBoxId);
            newOrder.setPinCode(incident.getRecoveryBoxPin());
            newOrder.setPinCodeIssuedAt(LocalDateTime.now());
        }

        // Ô nhận chuyển hẳn sang đơn giao lại: đơn cũ (đã đóng) không còn giữ ô, để không đường nhả ô nào của
        // đơn cũ lấy mất ô của đơn mới.
        Long boxId = oldOrder.getReservedBoxId();
        newOrder.setReservedBoxId(boxId);
        newOrder.setReceiveBoxId(boxId);

        Map<Long, String> lockerNames = resolveLockerLabels(hubLockerId, oldOrder.getSourceLockerId());
        String recoveryStationName = incident != null ? incident.getRecoveryStationName() : null;
        boolean inStationKiosk = atRecoveryStation || custodyBoxId != null;
        String kioskName = firstNonBlank(
                recoveryStationName,
                lockerNames.get(sourceLockerId),
                sourceLockerId != null ? "#" + sourceLockerId : null);
        String warehousePlace = hubLockerId != null
                ? firstNonBlank(recoveryStationName, lockerNames.get(hubLockerId), "tủ #" + hubLockerId)
                : null;
        String targetKioskName = firstNonBlank(
                lockerNames.get(oldOrder.getSourceLockerId()),
                oldOrder.getSourceLockerId() != null ? "#" + oldOrder.getSourceLockerId() : "trạm bay");

        String originShort;
        String originSummary;
        String transferNote;
        if (inStationKiosk) {
            String stationPart = kioskName != null ? "Kiosk " + kioskName : "Kiosk trạm bay";
            originShort = stationPart;
            if (custodyBoxId != null) {
                Integer boxNum = incident.getRecoveryBoxNumber();
                String boxPart = "Ô #" + (boxNum != null ? boxNum : custodyBoxId);
                originSummary = stationPart + " (" + boxPart + ")";
                transferNote = "Kiện đang khoá tại " + stationPart + " · " + boxPart
                        + (incident.getRecoveryBoxPin() != null ? " (Mã mở ô: " + incident.getRecoveryBoxPin() + ")" : "")
                        + " — mở ô lấy kiện cân và nạp lên drone.";
            } else {
                originSummary = stationPart;
                transferNote = "Kiện đang giữ tại " + stationPart
                        + " (bàn giao trực tiếp cho nhân viên trạm) — nhận kiện và nạp lên drone.";
            }
        } else {
            originShort = warehousePlace != null ? "Kho (" + warehousePlace + ")" : "Kho lưu trữ";
            originSummary = originShort;
            transferNote = "Kiện đang ở " + originShort
                    + " — mang kiện tới Kiosk " + targetKioskName + " trước khi nạp lên drone.";
        }

        Long assignedDroneTechId = resolveAssignedDroneTechnician(incident);
        if (assignedDroneTechId != null) {
            transferNote += " Đơn giao lại được giao cho KTV drone đã thu hồi kiện — mở danh sách đơn để chọn drone, "
                    + "nạp hàng và phóng.";
        }

        // Vì hàng đã được KTV thu hồi về trạm/kho nên đơn mới BỎ QUA LUÔN bước lấy hàng tận nhà
        newOrder.setPickupAddress(null);
        newOrder.setPickupLatitude(null);
        newOrder.setPickupLongitude(null);
        newOrder.setPickupNote(null);
        newOrder.setPickupDistanceMeters(null);
        newOrder.setParcelDroppedAt(LocalDateTime.now()); // Hàng đã sẵn sàng tại Kiosk/Kho để nạp lên drone

        // Thông tin chi tiết kiện hàng
        newOrder.setParcelWeightGrams(oldOrder.getParcelWeightGrams());
        newOrder.setParcelCategory(oldOrder.getParcelCategory());
        newOrder.setParcelLengthCm(oldOrder.getParcelLengthCm());
        newOrder.setParcelWidthCm(oldOrder.getParcelWidthCm());
        newOrder.setParcelHeightCm(oldOrder.getParcelHeightCm());
        newOrder.setParcelDeclaredValue(oldOrder.getParcelDeclaredValue());
        newOrder.setParcelFragile(oldOrder.getParcelFragile());
        // Đổi trạm cất cánh thì quãng bay của đơn cũ không còn đúng.
        newOrder.setRouteDistanceMeters(launchFromHub ? null : oldOrder.getRouteDistanceMeters());
        newOrder.setProhibitedItemsDeclaredAt(LocalDateTime.now());
        newOrder.setType("DRONE_DELIVERY");
        newOrder.setServiceCategory("DRONE_DELIVERY");
        newOrder.setFulfillmentMode(oldOrder.getFulfillmentMode());

        // Giao lại miễn phí (toàn bộ cước phí = 0đ, trạng thái PAID)
        newOrder.setPaymentStatus("PAID");
        newOrder.setPaidAt(LocalDateTime.now());
        newOrder.setPaidAmount(BigDecimal.ZERO);
        newOrder.setTotalPrice(BigDecimal.ZERO);
        newOrder.setOriginalPrice(BigDecimal.ZERO);
        newOrder.setShippingFee(BigDecimal.ZERO);
        newOrder.setDescription("Giao lại miễn phí từ " + originSummary + " sau sự cố " + incidentCode
                + " (đơn cũ: " + oldOrder.getOrderCode() + ")");
        newOrder.setCustomerNote("Giao lại miễn phí từ " + originShort + " · Thay thế đơn "
                + oldOrder.getOrderCode() + " (sự cố " + incidentCode + ")");
        newOrder.setStaffNote(transferNote);

        // Kiện đã sẵn sàng tại trạm/kho: nếu người thu hồi là KTV drone thì giao thẳng đơn giao lại
        // cho KTV đó thực hiện (nhận đơn, chọn drone, nạp và phóng); nếu là KTV tủ thì vào hàng chờ chung.
        newOrder.setStaffId(assignedDroneTechId);
        newOrder.setStatus("AWAITING_DISPATCH");
        newOrder.setDeliveryStage("AWAITING_DISPATCH");
        newOrder = orderRepository.save(newOrder);
        // Ghi nhận lịch sử tạo đơn mới
        OrderStatusHistory newHistory = new OrderStatusHistory();
        newHistory.setOrderId(newOrder.getId());
        newHistory.setOldStatus(null);
        newHistory.setNewStatus(newOrder.getDeliveryStage());
        newHistory.setChangedByUserId(customerUserId);
        newHistory.setNote("Khởi tạo đơn giao lại miễn phí từ " + originSummary + " sau sự cố " + incidentCode
                + " (thay thế đơn " + oldOrder.getOrderCode() + "). " + transferNote);
        historyRepository.save(newHistory);

        // ĐÓNG ĐƠN CŨ với trạng thái rõ ràng
        String oldStage = oldOrder.getDeliveryStage();
        oldOrder.setStatus("CANCELED");
        oldOrder.setDeliveryStage("DROP_REPORTED");
        oldOrder.setStaffNote("Đóng đơn do sự cố rơi kiện (" + incidentCode + "). Đã tạo đơn mới giao lại miễn phí: " + newOrderCode);
        oldOrder.setReservedBoxId(null);
        oldOrder.setReceiveBoxId(null);
        orderRepository.save(oldOrder);

        OrderStatusHistory oldHistory = new OrderStatusHistory();
        oldHistory.setOrderId(oldOrder.getId());
        oldHistory.setOldStatus(oldStage);
        oldHistory.setNewStatus("CANCELED");
        oldHistory.setChangedByUserId(customerUserId);
        oldHistory.setNote("Đóng đơn do sự cố rơi kiện (" + incidentCode + "). Đã chuyển giao lại qua đơn mới: " + newOrderCode);
        historyRepository.save(oldHistory);

        // Cập nhật incident sang mã đơn mới
        if (incident != null) {
            incident.setRedeliveryOrderId(newOrder.getId());
            incidentRepository.save(incident);
        }

        if (assignedDroneTechId != null) {
            notifyAssignedDroneTechnicianAfterCommit(
                    assignedDroneTechId, newOrder.getId(), newOrderCode, incidentCode, originShort);
        }

        log.info("Closed old order {} and created new redelivery order {} from {} for incident {} (assignedDroneTechId={})",
                oldOrder.getOrderCode(), newOrderCode, originSummary, incidentCode, assignedDroneTechId);
        return new Submission(true, true, newOrder.getId(),
                "Đã tạo đơn mới " + newOrderCode + " giao lại miễn phí từ " + originShort
                        + " và đóng đơn cũ " + oldOrder.getOrderCode());
    }

    private Map<Long, String> resolveLockerLabels(Long... ids) {
        if (lockerLookupClient == null) {
            return Map.of();
        }
        Set<Long> uniqueIds = new LinkedHashSet<>();
        for (Long id : ids) {
            if (id != null) {
                uniqueIds.add(id);
            }
        }
        if (uniqueIds.isEmpty()) {
            return Map.of();
        }
        try {
            var response = lockerLookupClient.getLockers(uniqueIds);
            if (response == null || response.data() == null) {
                return Map.of();
            }
            Map<Long, String> labels = new LinkedHashMap<>();
            for (LockerInfo locker : response.data()) {
                if (locker != null && locker.id() != null) {
                    String label = firstNonBlank(locker.name(), locker.code());
                    if (label != null) {
                        labels.put(locker.id(), label);
                    }
                }
            }
            return labels;
        } catch (RuntimeException ex) {
            log.debug("Could not resolve locker names for redelivery note {}: {}", uniqueIds, ex.getMessage());
            return Map.of();
        }
    }

    private static String firstNonBlank(String... candidates) {
        for (String candidate : candidates) {
            if (StringUtils.hasText(candidate)) {
                return candidate.trim();
            }
        }
        return null;
    }

    private Long resolveAssignedDroneTechnician(DroneParcelIncident incident) {
        if (incident == null || incident.getRecoveryAssignedToUserId() == null) {
            return null;
        }
        Long techId = incident.getRecoveryAssignedToUserId();
        if (userClient != null) {
            try {
                var resp = userClient.getUser(techId);
                UserSummary user = resp == null ? null : resp.data();
                if (user != null && user.roles() != null && !user.roles().isEmpty()) {
                    return user.roles().contains("DRONE_TECHNICIAN") ? techId : null;
                }
            } catch (RuntimeException ex) {
                log.debug("Could not verify role of recovery technician {}: {}", techId, ex.getMessage());
            }
        }
        if (offerRepository != null && incident.getId() != null) {
            DroneRecoveryOffer offer = offerRepository
                    .findByIncidentIdAndTechnicianId(incident.getId(), techId)
                    .orElse(null);
            if (offer != null && "DRONE_TECHNICIAN".equalsIgnoreCase(offer.getTechnicianType())) {
                return techId;
            }
        }
        return null;
    }

    private void notifyAssignedDroneTechnicianAfterCommit(
            Long technicianId, Long orderId, String orderCode, String incidentCode, String originShort) {
        if (notificationClient == null || technicianId == null) {
            return;
        }
        Runnable send = () -> {
            try {
                notificationClient.requestNotification(new NotificationRequest(
                        technicianId,
                        "Đơn giao lại từ sự cố " + incidentCode,
                        "Khách đã đồng ý giao lại qua đơn " + orderCode + " tại " + originShort
                                + ". Bạn được giao thực hiện đơn này — vào nhận đơn, nạp hàng và phóng.",
                        "DRONE_ORDER_CREATED",
                        orderId,
                        "DELIVERY"));
            } catch (RuntimeException ex) {
                log.debug("Could not notify recovery drone technician {} about redelivery order {}: {}",
                        technicianId, orderCode, ex.getMessage());
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    send.run();
                }
            });
        } else {
            send.run();
        }
    }
}
