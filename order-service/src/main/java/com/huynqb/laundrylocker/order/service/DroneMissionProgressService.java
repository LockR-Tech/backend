package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.audit.ActionLog;
import com.huynqb.laundrylocker.common.dto.NotificationRequest;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.common.exception.NotFoundException;
import com.huynqb.laundrylocker.order.client.LockerClient;
import com.huynqb.laundrylocker.order.client.LockerDroneClient;
import com.huynqb.laundrylocker.order.client.NotificationClient;
import com.huynqb.laundrylocker.order.client.UserClient;
import com.huynqb.laundrylocker.order.dto.DeliveryStatusNotificationRequest;
import com.huynqb.laundrylocker.order.dto.DroneStatusTransitionRequest;
import com.huynqb.laundrylocker.order.dto.GuestNotification;
import com.huynqb.laundrylocker.order.model.DroneMission;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.model.OrderStatusHistory;
import com.huynqb.laundrylocker.order.repository.DroneMissionRepository;
import com.huynqb.laundrylocker.order.repository.LockerOrderRepository;
import com.huynqb.laundrylocker.order.repository.OrderStatusHistoryRepository;
import com.huynqb.laundrylocker.order.settings.OrderRules;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Đẩy một nhiệm vụ drone sang chặng bay kế tiếp. Dùng chung cho hai nguồn:
 * bộ giả lập (đơn DEMO, tự chạy theo thời gian) và điều phối viên xác nhận tay
 * (đơn STANDARD, khi chưa có telemetry tự báo chặng). Một chỗ duy nhất để hai
 * nguồn không lệch nhau về trạng thái ô, PIN, thông báo và nhật ký hành trình.
 */
@Service
@RequiredArgsConstructor
public class DroneMissionProgressService {

    /// Các chặng drone đang ở trên không — còn chặng kế tiếp để đẩy.
    public static final List<String> IN_FLIGHT_STAGES =
            List.of("LAUNCHING", "DEPARTED", "EN_ROUTE", "APPROACHING", "ARRIVED");

    private static final ZoneId DISPLAY_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final DateTimeFormatter DEADLINE_FORMAT = DateTimeFormatter.ofPattern("HH:mm 'ngày' dd/MM/yyyy");

    private final DroneMissionRepository missionRepository;
    private final LockerOrderRepository orderRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final NotificationClient notificationClient;
    private final LockerDroneClient lockerDroneClient;
    private final LockerClient lockerClient;
    private final UserClient userClient;
    private final OrderRules rules;
    private final DroneDeliveryMailer mailer;

    @Autowired(required = false)
    private ObjectProvider<ActionLog> actionLog;

    /// F1-G19 — hàng vào ô thì drone bay về trạm (RETURNING) thay vì rảnh ngay tại tủ nhận.
    @Autowired(required = false)
    private DroneReturnFlightService returnFlight;

    @Autowired(required = false)
    private DroneDemoFlightLogService demoFlightLogs;

    void setReturnFlight(DroneReturnFlightService returnFlight) {
        this.returnFlight = returnFlight;
    }

    /// Chặng kế tiếp của một mission đang bay; null nếu mission không ở chặng bay.
    public static String nextStage(String missionStatus) {
        return switch (missionStatus == null ? "" : missionStatus) {
            case "LAUNCHING" -> "DEPARTED";
            case "DEPARTED" -> "EN_ROUTE";
            case "EN_ROUTE" -> "APPROACHING";
            case "APPROACHING" -> "ARRIVED";
            case "ARRIVED" -> "READY_FOR_PICKUP";
            default -> null;
        };
    }

    /**
     * Điều phối viên đã tiếp nhận nhiệm vụ xác nhận drone sang chặng kế tiếp. Chỉ cho
     * đơn không chạy DEMO: đơn DEMO do bộ giả lập đẩy, cho đẩy tay nữa thì hai nguồn
     * giành nhau và nhảy cóc chặng.
     */
    @Transactional
    public String advanceByOperator(Long orderId, Long userId) {
        return advanceByOperator(orderId, userId, null);
    }

    /// Như trên; `expectedStage` (tuỳ chọn) là chặng app đang hiển thị. Telemetry có thể đã đẩy
    /// nhiệm vụ sang chặng sau trong lúc điều phối viên bấm — khi đó từ chối (409) thay vì nhảy
    /// thêm một chặng mà người bấm chưa thấy.
    @Transactional
    public String advanceByOperator(Long orderId, Long userId, String expectedStage) {
        LockerOrder order = orderRepository
                .findByIdForUpdate(orderId)
                .orElseThrow(() -> new NotFoundException("Order", orderId));
        if (!"DRONE_DELIVERY".equals(order.getType())) {
            throw new BusinessException("DRONE_ORDER_REQUIRED", "Order is not a drone delivery order");
        }
        DroneMission mission = missionRepository
                .findByOrderId(orderId)
                .orElseThrow(() -> new NotFoundException("DroneMission", orderId));
        if (!Objects.equals(mission.getAssignedByUserId(), userId)) {
            throw new BusinessException(
                    "DRONE_MISSION_NOT_ASSIGNED_TO_USER",
                    "Only the drone technician who accepted this mission may operate it");
        }
        if ("DEMO".equalsIgnoreCase(order.getFulfillmentMode())) {
            throw new BusinessException(
                    "DRONE_STAGE_AUTOMATED", "Demo missions advance automatically and cannot be advanced by hand");
        }
        if (StringUtils.hasText(expectedStage)
                && !expectedStage.trim().equalsIgnoreCase(String.valueOf(mission.getStatus()))) {
            throw new BusinessException(
                    "DRONE_STAGE_CHANGED",
                    "Chặng bay đã đổi sang " + mission.getStatus() + ", vui lòng tải lại trước khi xác nhận.",
                    HttpStatus.CONFLICT);
        }
        String previousStage = mission.getStatus();
        String next = nextStage(previousStage);
        if (next == null) {
            throw new BusinessException("DRONE_MISSION_STATUS_INVALID", "Drone mission is not in flight");
        }
        advance(order, mission, userId, "Điều phối viên xác nhận: " + stageLabel(next));
        OrderActionAudit.recordOrder(
                actionLog, "DRONE_STAGE_ADVANCED", order, previousStage, next, mission.getDroneCode(), userId);
        return next;
    }

    /**
     * Chuyển mission sang chặng kế tiếp và ghi nhật ký. Ở chặng cuối (hàng vào ô):
     * đơn sang STORING, ô nhận sang OCCUPIED, cấp PIN + hạn nhận, trả drone về IDLE và
     * gửi mã cho người nhận.
     */
    @Transactional
    public void advance(LockerOrder order, DroneMission mission, Long actorUserId, String note) {
        String previousStage = order.getDeliveryStage();
        String nextStage = nextStage(mission.getStatus());
        if (nextStage == null) {
            return;
        }
        assertForwardTransition(order, mission, nextStage);

        boolean deposited = "READY_FOR_PICKUP".equals(nextStage);
        if (deposited) {
            mission.setStatus("DEPOSITED");
            mission.setDepositedAt(LocalDateTime.now());
            mission.setDepositedByUserId(actorUserId);
            order.setStatus("STORING");
            order.setDeliveryStage(nextStage);
            order.setPinCode(String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000)));
            order.setPinCodeIssuedAt(LocalDateTime.now());
            order.setPickupDeadline(LocalDateTime.now().plusHours(rules.dronePickupHours()));
        } else {
            mission.setStatus(nextStage);
            if ("ARRIVED".equals(nextStage)) {
                mission.setLandedAt(LocalDateTime.now());
            }
            order.setDeliveryStage(nextStage);
        }
        missionRepository.save(mission);
        orderRepository.save(order);

        OrderStatusHistory history = new OrderStatusHistory();
        history.setOrderId(order.getId());
        history.setOldStatus(previousStage);
        history.setNewStatus(nextStage);
        history.setChangedByUserId(actorUserId);
        history.setNote(note);
        historyRepository.save(history);

        if (deposited) {
            occupyDestinationBoxQuietly(order);
            startReturnFlight(order, mission);
            recordDemoFlightLogQuietly(order, mission);
        }
        if (List.of("DEPARTED", "APPROACHING", "ARRIVED", "READY_FOR_PICKUP").contains(nextStage)) {
            notifyStageQuietly(order, nextStage);
        }
        if (deposited) {
            sendPickupCodeQuietly(order);
        }
    }

    /// Thứ tự chặng bay; chặng cuối READY_FOR_PICKUP là "hàng đã vào ô".
    static final List<String> FLIGHT_ORDER =
            List.of("LAUNCHING", "DEPARTED", "EN_ROUTE", "APPROACHING", "ARRIVED", "READY_FOR_PICKUP");

    /**
     * Chặn mọi chuyển chặng không hợp lệ, dù nguồn là KTV, telemetry, bộ giả lập hay sự kiện MQTT từ tủ:
     * <ul>
     *   <li>đơn phải còn đang giao (AWAITING_DISPATCH) — đơn đã huỷ / thất bại / hết hạn / đã vào ô thì không;</li>
     *   <li>chặng của đơn và của nhiệm vụ phải khớp (không ghi đè dữ liệu đã cũ);</li>
     *   <li>chỉ đi tới, không lùi, không lặp lại chặng hiện tại;</li>
     *   <li>"hàng đã vào ô" chỉ đi được từ "đã tới" (ARRIVED).</li>
     * </ul>
     */
    static void assertForwardTransition(LockerOrder order, DroneMission mission, String targetStage) {
        String current = mission.getStatus();
        int from = FLIGHT_ORDER.indexOf(current);
        int to = FLIGHT_ORDER.indexOf(targetStage);
        boolean valid = "DRONE_DELIVERY".equals(order.getType())
                && "AWAITING_DISPATCH".equals(order.getStatus())
                && Objects.equals(current, order.getDeliveryStage())
                && from >= 0
                && to > from
                && (!"READY_FOR_PICKUP".equals(targetStage) || "ARRIVED".equals(current));
        if (!valid) {
            throw new BusinessException(
                    "DRONE_STAGE_TRANSITION_INVALID",
                    "Không thể chuyển đơn #" + order.getId() + " từ " + order.getStatus() + "/" + current
                            + " sang " + targetStage,
                    HttpStatus.CONFLICT);
        }
    }

    public static String stageLabel(String stage) {
        return switch (stage == null ? "" : stage) {
            case "LAUNCHING" -> "drone đang khởi phóng";
            case "DEPARTED" -> "drone đã rời trạm";
            case "EN_ROUTE" -> "drone đang trên đường";
            case "APPROACHING" -> "drone sắp tới tủ nhận";
            case "ARRIVED" -> "drone đã tới tủ nhận";
            case "READY_FOR_PICKUP" -> "hàng đã vào ô tủ nhận";
            default -> stage;
        };
    }

    /// Hàng đã nằm trong ô ⇒ ô phải là OCCUPIED chứ không còn là "đang giữ chỗ".
    /// Trạng thái ô chỉ là bản sao của đơn: lỗi đồng bộ không được chặn việc giao hàng.
    private void occupyDestinationBoxQuietly(LockerOrder order) {
        Long boxId = order.getReservedBoxId() != null ? order.getReservedBoxId() : order.getSendBoxId();
        if (boxId == null) {
            return;
        }
        try {
            lockerClient.occupyBox(boxId);
        } catch (Exception ignored) {
            // Job đối soát ô sẽ sửa sau.
        }
    }

    /// Hàng đã vào ô: drone bay về trạm nhà và chờ xác nhận đã về (F1-G19). Chỉ khi không có service bay về
    /// (test dựng tay) mới trả drone về IDLE ngay như trước.
    private void startReturnFlight(LockerOrder order, DroneMission mission) {
        if (returnFlight != null) {
            returnFlight.start(order, mission);
        } else {
            releaseDroneQuietly(mission);
        }
    }

    private void recordDemoFlightLogQuietly(LockerOrder order, DroneMission mission) {
        if (demoFlightLogs == null) {
            return;
        }
        try {
            demoFlightLogs.recordForCompletedDemoFlightIfOffline(order, mission);
        } catch (Exception ignored) {
            // Demo blackbox logging must never block delivery completion.
        }
    }
    private void releaseDroneQuietly(DroneMission mission) {
        if (mission.getDroneUnitId() == null) {
            return;
        }
        try {
            lockerDroneClient.transitionDroneStatus(
                    mission.getDroneUnitId(), new DroneStatusTransitionRequest("IN_FLIGHT", "IDLE", null));
        } catch (Exception ignored) {
            // A delivered parcel stays authoritative even if fleet status sync is temporarily unavailable.
        }
    }

    /// Báo chặng cho người nhận có tài khoản, và cho người gửi nếu là người khác. Người gửi đơn cho người khác
    /// không ra tủ lấy hàng ⇒ nhận câu trung tính (không "vui lòng ra nhận"); người gửi tự nhận thì như người nhận.
    private void notifyStageQuietly(LockerOrder order, String stage) {
        Long receiver = order.getReceiverUserId();
        Long sender = order.getUserId();
        if (receiver != null) {
            notifyStage(order, receiver, stage, false);
        }
        if (sender != null && !sender.equals(receiver)) {
            notifyStage(order, sender, stage, !senderReceivesSelf(order));
        }
    }

    private void notifyStage(LockerOrder order, Long userId, String stage, boolean toSender) {
        String note = null;
        if ("READY_FOR_PICKUP".equals(stage)) {
            note = toSender ? senderStorageNotice(order) : storageNotice(order);
        }
        try {
            notificationClient.notifyDeliveryStatus(new DeliveryStatusNotificationRequest(
                    order.getId(), userId, stage.toLowerCase(), etaFor(stage), note,
                    toSender ? DeliveryStatusNotificationRequest.SENDER : null));
        } catch (Exception ignored) {
            // Stage progression remains authoritative if notification-service is down.
        }
    }

    /**
     * Người đặt đơn cũng là người ra tủ lấy hàng: đơn không ghi người nhận có tài khoản, và số người nhận trống
     * hoặc trùng số người gửi. Khớp {@code droneBookerReceivesSelf} trên app.
     */
    boolean senderReceivesSelf(LockerOrder order) {
        Long receiver = order.getReceiverUserId();
        if (receiver != null) {
            return receiver.equals(order.getUserId());
        }
        String receiverPhone = normalizePhone(order.getReceiverPhone());
        if (receiverPhone.isEmpty()) {
            return true;
        }
        return receiverPhone.equals(normalizePhone(senderPhoneQuietly(order)));
    }

    private String senderPhoneQuietly(LockerOrder order) {
        if (StringUtils.hasText(order.getSenderPhone())) {
            return order.getSenderPhone();
        }
        if (order.getUserId() == null || userClient == null) {
            return null;
        }
        try {
            var account = userClient.getUser(order.getUserId());
            return account == null || account.data() == null ? null : account.data().phoneNumber();
        } catch (Exception ignored) {
            return null;
        }
    }

    /// `+84 912-345 678` và `0912345678` là cùng một số.
    static String normalizePhone(String phone) {
        String digits = phone == null ? "" : phone.replaceAll("\\D", "");
        if (digits.startsWith("84") && digits.length() > 9) {
            digits = "0" + digits.substring(2);
        }
        return digits;
    }

    /// Câu hạn lấy hàng cho người gửi: người nhận mới là người phải lấy.
    private String senderStorageNotice(LockerOrder order) {
        return "Người nhận cần lấy hàng trước " + deadlineText(order) + ".";
    }

    /// "Đơn hàng được lưu trữ 24 giờ, vui lòng lấy trước 14:30 ngày 01/11/2026." — mọi kênh báo cùng một câu.
    private String storageNotice(LockerOrder order) {
        return "Đơn hàng được lưu trữ " + rules.dronePickupHours() + " giờ, vui lòng lấy trước "
                + deadlineText(order) + ".";
    }

    /// SMS chỉ dùng chữ không dấu.
    private static String smsDeadlineText(LockerOrder order) {
        return deadlineText(order).replace("ngày", "ngay").replace("chưa xác định", "chua xac dinh");
    }

    private static String deadlineText(LockerOrder order) {
        return order.getPickupDeadline() == null
                ? "chưa xác định"
                : DEADLINE_FORMAT.format(
                        order.getPickupDeadline().atZone(ZoneOffset.UTC).withZoneSameInstant(DISPLAY_ZONE));
    }

    /**
     * Gửi mã mở ô cho người nhận khi hàng vào tủ, rồi ghi vào nhật ký hành trình đã gửi
     * lúc nào, qua kênh nào — khách, điều phối viên và admin đều thấy người nhận đã có mã chưa.
     *
     * <p>Thử MỌI kênh có thể, không dừng ở kênh đầu thành công:
     * <ul>
     *   <li>thông báo trong app — người nhận có tài khoản và khác người đặt (người đặt tự
     *       nhận thì xem mã ngay trong đơn);</li>
     *   <li>email — email tài khoản người nhận, hoặc email người đặt nhập cho người nhận
     *       chưa có tài khoản;</li>
     *   <li>SMS — người nhận chưa có tài khoản, tới số ghi trên đơn.</li>
     * </ul>
     * Không bao giờ ném lỗi: hỏng kênh nhắn tin không được làm hỏng việc giao hàng.
     */
    private void sendPickupCodeQuietly(LockerOrder order) {
        Long receiver = order.getReceiverUserId();
        boolean receiverIsSender = receiver != null && receiver.equals(order.getUserId());
        List<String> reached = new ArrayList<>();
        String where = whereQuietly(order);

        if (receiver != null && !receiverIsSender && sendInAppQuietly(order, receiver, where)) {
            reached.add("thông báo trong app");
        }

        String email = rules.receiverNotifyEmail() ? receiverEmail(order, receiver) : null;
        String phone = receiver == null ? order.getReceiverPhone() : null;
        if (StringUtils.hasText(email) || StringUtils.hasText(phone)) {
            GuestNotification.Result result = sendOutOfBandQuietly(order, phone, email, where);
            if (result.emailSent()) {
                reached.add("email " + maskEmail(email));
            }
            if (result.smsSent()) {
                reached.add("SMS " + phone);
            }
        }

        String note;
        if (!reached.isEmpty()) {
            note = "Đã gửi mã nhận hàng cho người nhận qua " + String.join(", ", reached) + ".";
        } else if (receiverIsSender) {
            note = "Người đặt tự nhận hàng — mã mở ô có trong đơn hàng.";
        } else {
            note = "Chưa gửi được mã nhận hàng cho người nhận — người gửi cần tự chuyển mã trong đơn.";
        }
        recordQuietly(order, note);
    }

    /// "Tủ Lock.R Q1 (12 Lê Lợi) · Ô số 3" — người nhận phải biết tới tủ nào, mở ô số mấy.
    private String whereQuietly(LockerOrder order) {
        try {
            String where = mailer == null ? null : mailer.destinationWithBox(order);
            return StringUtils.hasText(where) ? where : "tủ #" + order.getDestinationLockerId();
        } catch (Exception ignored) {
            return "tủ #" + order.getDestinationLockerId();
        }
    }

    private boolean sendInAppQuietly(LockerOrder order, Long receiver, String where) {
        try {
            notificationClient.requestNotification(new NotificationRequest(
                    receiver,
                    "Mã nhận hàng giao bằng drone",
                    "Kiện hàng " + order.getOrderCode() + " đã vào " + where + ". Mã mở ô: " + order.getPinCode()
                            + ". " + storageNotice(order),
                    "DRONE_DELIVERY_STATUS_CHANGED",
                    order.getId(),
                    "ORDER"));
            return true;
        } catch (Exception ignored) {
            return false;
        }
    }

    private GuestNotification.Result sendOutOfBandQuietly(
            LockerOrder order, String phone, String email, String where) {
        String name = StringUtils.hasText(order.getReceiverName()) ? " " + order.getReceiverName() : "";
        String emailBody = "Xin chào" + name + ",\n\n"
                + "Kiện hàng giao bằng drone của bạn đã nằm trong tủ Lock.R.\n\n"
                + "Mã đơn: " + order.getOrderCode() + "\n"
                + "Lấy tại: " + where + "\n"
                + "Mã mở ô: " + order.getPinCode() + "\n"
                + storageNotice(order) + "\n\n"
                + "Nhập mã này trên màn hình tủ để mở ô và lấy hàng. Không chia sẻ mã cho người khác.\n";
        try {
            var response = notificationClient.notifyGuest(new GuestNotification.Request(
                    phone,
                    email,
                    "Mã mở tủ Lock.R cho đơn " + order.getOrderCode(),
                    "Lock.R: Kien hang " + order.getOrderCode() + " giao bang drone da vao " + where
                            + ". Ma mo tu: " + order.getPinCode() + ". Luu tru " + rules.dronePickupHours()
                            + " gio, lay truoc " + smsDeadlineText(order) + ".",
                    emailBody).inLanguage(RecipientLanguage.receiver(userClient, order)));
            GuestNotification.Result result = response == null ? null : response.data();
            return result == null ? new GuestNotification.Result(false, false, false, false) : result;
        } catch (Exception ignored) {
            return new GuestNotification.Result(false, false, false, false);
        }
    }

    /// Email người đặt nhập cho người nhận được ưu tiên; không có thì lấy email tài khoản người nhận.
    private String receiverEmail(LockerOrder order, Long receiver) {
        if (StringUtils.hasText(order.getReceiverEmail())) {
            return order.getReceiverEmail().trim();
        }
        if (receiver == null) {
            return null;
        }
        try {
            var account = userClient.getUser(receiver);
            return account == null || account.data() == null ? null : account.data().email();
        } catch (Exception ignored) {
            return null;
        }
    }

    /// `khacquan@gmail.com` ⇒ `kh***@gmail.com`: nhật ký hiện cho cả người gửi lẫn nhân viên.
    static String maskEmail(String email) {
        int at = email == null ? -1 : email.indexOf('@');
        if (at <= 0) {
            return "***";
        }
        return email.substring(0, Math.min(2, at)) + "***" + email.substring(at);
    }

    private void recordQuietly(LockerOrder order, String note) {
        try {
            OrderStatusHistory history = new OrderStatusHistory();
            history.setOrderId(order.getId());
            history.setOldStatus("READY_FOR_PICKUP");
            history.setNewStatus("READY_FOR_PICKUP");
            history.setNote(note);
            historyRepository.save(history);
        } catch (Exception ignored) {
            // Nhật ký gửi mã chỉ để hiển thị, không được làm hỏng việc giao hàng.
        }
    }

    private static String etaFor(String stage) {
        return switch (stage) {
            case "DEPARTED" -> "8 phút";
            case "EN_ROUTE" -> "6 phút";
            case "APPROACHING" -> "2 phút";
            case "ARRIVED", "READY_FOR_PICKUP" -> "0 phút";
            default -> null;
        };
    }

    @Transactional
    public void advanceToStage(LockerOrder order, DroneMission mission, String targetStage, Long actorUserId, String note) {
        if (targetStage == null) {
            return;
        }
        assertForwardTransition(order, mission, targetStage);
        String previousStage = order.getDeliveryStage();

        boolean deposited = "READY_FOR_PICKUP".equals(targetStage);
        if (deposited) {
            mission.setStatus("DEPOSITED");
            mission.setDepositedAt(LocalDateTime.now());
            mission.setDepositedByUserId(actorUserId);
            order.setStatus("STORING");
            order.setDeliveryStage(targetStage);
            order.setPinCode(String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000)));
            order.setPinCodeIssuedAt(LocalDateTime.now());
            order.setPickupDeadline(LocalDateTime.now().plusHours(rules.dronePickupHours()));
        } else {
            mission.setStatus(targetStage);
            if ("ARRIVED".equals(targetStage)) {
                mission.setLandedAt(LocalDateTime.now());
            }
            order.setDeliveryStage(targetStage);
        }
        missionRepository.save(mission);
        orderRepository.save(order);

        OrderStatusHistory history = new OrderStatusHistory();
        history.setOrderId(order.getId());
        history.setOldStatus(previousStage);
        history.setNewStatus(targetStage);
        history.setChangedByUserId(actorUserId);
        history.setNote(note);
        historyRepository.save(history);

        if (deposited) {
            occupyDestinationBoxQuietly(order);
            startReturnFlight(order, mission);
            recordDemoFlightLogQuietly(order, mission);
        }
        if (List.of("DEPARTED", "APPROACHING", "ARRIVED", "READY_FOR_PICKUP").contains(targetStage)) {
            notifyStageQuietly(order, targetStage);
        }
        if (deposited) {
            sendPickupCodeQuietly(order);
        }
    }

}
