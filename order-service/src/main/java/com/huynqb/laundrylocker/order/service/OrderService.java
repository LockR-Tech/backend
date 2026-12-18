package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.dto.ApiResponse;
import com.huynqb.laundrylocker.common.dto.NotificationRequest;
import com.huynqb.laundrylocker.common.dto.OrderSummary;
import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.event.CatalogChangeEvents;
import com.huynqb.laundrylocker.common.event.DomainEvent;
import com.huynqb.laundrylocker.common.event.DomainEventNames;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.common.exception.NotFoundException;
import com.huynqb.laundrylocker.common.util.BusinessTime;
import com.huynqb.laundrylocker.order.client.LockerCellClient;
import com.huynqb.laundrylocker.order.client.LockerClient;
import com.huynqb.laundrylocker.order.client.LockerLookupClient;
import com.huynqb.laundrylocker.order.client.LockerTaskClient;
import com.huynqb.laundrylocker.order.client.NotificationClient;
import com.huynqb.laundrylocker.order.client.StoreLookupClient;
import com.huynqb.laundrylocker.order.client.UserClient;
import com.huynqb.laundrylocker.order.dto.BoxIncidentNotice;
import com.huynqb.laundrylocker.order.dto.*;
import com.huynqb.laundrylocker.order.dto.admin.LockerInfo;
import com.huynqb.laundrylocker.order.model.*;
import com.huynqb.laundrylocker.order.repository.*;
import com.huynqb.laundrylocker.order.settings.OrderRules;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import com.huynqb.laundrylocker.common.util.DeleteReason;

@Slf4j
@Service
@RequiredArgsConstructor
public class OrderService {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Set<String> CANCELABLE = Set.of("INITIALIZED", "RESERVED", "WAITING", "AWAITING_DISPATCH");

    /// Đóng phần giao lại của sự cố rơi kiện khi đơn giao lại hoàn tất. `@Lazy` cắt vòng phụ thuộc; null trong
    /// unit test dựng OrderService bằng tay.
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    private DroneParcelIncidentService droneParcelIncidentService;

    /// Mã lấy hàng tận nhà của đơn drone — người gửi đọc cho KTV khi KTV tới; hiện ở chi tiết đơn (test 2026-10-29
    /// khách chỉ thấy mã ở màn theo dõi). Null trong test đơn vị không dựng repository này.
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.huynqb.laundrylocker.order.repository.DronePickupRepository dronePickupRepository;

    /// Giao dịch ngắn cho phần ghi của hàm đọc (F3-G33). Null trong unit test dựng OrderService bằng tay.
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.transaction.PlatformTransactionManager transactionManager;
    private static final Set<String> PIN_RESETTABLE = Set.of("INITIALIZED", "STORING", "RETURNED");

    /// Bước admin được đổi tay (trạng thái hiện tại → đích). Đơn đã COMPLETED/CANCELED là đóng hẳn.
    /// Không có bước nào về INITIALIZED/STORING: bỏ hàng và cấp PIN người nhận chỉ đi qua confirm().
    private static final Map<String, Set<String>> STAFF_TRANSITIONS = Map.of(
            "INITIALIZED", Set.of("CANCELED"),
            "RESERVED", Set.of("CANCELED"),
            "WAITING", Set.of("CANCELED"),
            "AWAITING_DISPATCH", Set.of("CANCELED"),
            "STORING", Set.of("COMPLETED", "EXPIRED"),
            "RETURNED", Set.of("COMPLETED", "EXPIRED"),
            "READY", Set.of("COMPLETED"));

    private final LockerOrderRepository orderRepository;
    private final OrderDetailRepository detailRepository;
    private final OrderStatusHistoryRepository historyRepository;
    private final OrderRatingRepository ratingRepository;
    private final OrderComplaintRepository complaintRepository;
    private final PromotionRepository promotionRepository;
    private final PromotionUsageRepository promotionUsageRepository;
    private final PromotionClaimRepository promotionClaimRepository;
    private final RabbitTemplate rabbitTemplate;
    private final UserClient userClient;
    private final LockerClient lockerClient;
    private final LockerCellClient lockerCellClient;
    private final LockerLookupClient lockerLookupClient;
    private final NotificationClient notificationClient;
    private final QrTokenService qrTokenService;
    /// Giá, phí, thời hạn… admin cấu hình trên web (ADR-0005), không còn @Value cứng.
    private final OrderRules rules;
    /// Mã giảm giá + điểm thưởng của đơn: áp khi tạo, trả lại khi huỷ/hoàn tiền.
    private final OrderBenefitService benefits;
    /// Tủ áp dụng của mã giảm giá (mã/tên tủ) cho các API khuyến mãi.
    private final PromotionViews promotionViews;
    /// Đơn 0đ sau giảm giá: ghi PAID và chạy các bước "đã thanh toán" như payment.completed.
    private final PaidOrderEffects paidEffects;
    /// Giao phiếu cho KTV tủ / tra cửa hàng — tuỳ chọn để các test dựng OrderService bằng tay không phải truyền.
    private LockerTaskClient lockerTaskClient;
    private StoreLookupClient storeLookupClient;
    private ReceiverOrderQueryService receiverOrderQueryService;

    /// Sự cố rơi kiện đang giữ ô tủ ở trạm thu hồi — tuỳ chọn để unit test dựng OrderService bằng tay không gãy.
    private DroneParcelIncidentRepository droneParcelIncidentRepository;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setDroneParcelIncidentRepository(DroneParcelIncidentRepository droneParcelIncidentRepository) {
        this.droneParcelIncidentRepository = droneParcelIncidentRepository;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    @org.springframework.context.annotation.Lazy
    void setReceiverOrderQueryService(ReceiverOrderQueryService receiverOrderQueryService) {
        this.receiverOrderQueryService = receiverOrderQueryService;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setLockerTaskClient(LockerTaskClient lockerTaskClient) {
        this.lockerTaskClient = lockerTaskClient;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void setStoreLookupClient(StoreLookupClient storeLookupClient) {
        this.storeLookupClient = storeLookupClient;
    }

    /// `serverPrice` = giá server đã tính theo cấu hình (gửi hàng, thuê tủ); null ⇒ tính theo danh sách món.
    @Transactional
    public OrderResponse create(CreateOrderRequest request, BigDecimal serverPrice) {
        userClient.getUser(request.userId());
        LockerOrder order = new LockerOrder();
        order.setOrderCode(generateOrderCode());
        order.setUserId(request.userId());
        order.setReceiverId(request.receiverId());
        order.setReceiverPhone(request.receiverPhone());
        order.setReceiverName(request.receiverName());
        order.setLockerId(request.lockerId());
        order.setStoreId(request.storeId());
        order.setSendBoxId(resolveAndReserveSendBox(request));
        order.setType(StringUtils.hasText(request.type()) ? request.type().toUpperCase() : "STORAGE");
        order.setServiceCategory(
                StringUtils.hasText(request.serviceCategory()) ? request.serviceCategory().toUpperCase() : "STORAGE");
        order.setStatus("INITIALIZED");
        order.setPinCode(generatePinCode());
        order.setPinCodeIssuedAt(LocalDateTime.now());
        order.setCustomerNote(request.customerNote());
        order.setDeliveryAddress(request.deliveryAddress());
        order.setIntendedReceiveAt(request.intendedReceiveAt());
        if (request.estimatedWeight() != null) {
            order.setActualWeight(request.estimatedWeight());
        }

        LockerOrder saved = orderRepository.save(order);
        BigDecimal calculatedTotal = saveDetailsAndCalculate(saved.getId(), request);
        saved.setTotalPrice(serverPrice == null ? calculatedTotal : serverPrice);
        saved.setOriginalPrice(saved.getTotalPrice());
        // Giá gốc → mã giảm giá (kiểm theo tủ của đơn) → điểm thưởng trên phần còn lại.
        benefits.applyVouchers(saved,
                OrderBenefitService.normalizeCodes(request.promotionCode(), request.promotionCodes()),
                saved.getLockerId());
        benefits.redeemPoints(saved, request.pointsToUse());
        saved = orderRepository.save(saved);
        addHistory(saved.getId(), null, saved.getStatus(), saved.getUserId(), "Order created");
        Map<String, Object> payload = new HashMap<>();
        payload.put("orderId", saved.getId());
        payload.put("orderCode", saved.getOrderCode());
        payload.put("userId", saved.getUserId());
        payload.put("status", saved.getStatus());
        payload.put("type", saved.getType());
        publish(DomainEventNames.ORDER_CREATED, saved, payload);
        notifyQuietly(saved.getUserId(), "Đơn hàng mới", "Đơn hàng " + saved.getOrderCode() + " đã được tạo thành công", "ORDER_CREATED", saved.getId());
        // Mã giảm giá + điểm phủ hết tiền đơn ⇒ đã thanh toán ngay, không chờ cổng thanh toán.
        paidEffects.settleIfFree(saved);
        return toResponse(saved);
    }

    /// Đổi trạng thái thủ công (admin). Chỉ cho các bước chuyển trong [STAFF_TRANSITIONS] và đi
    /// qua đúng đường nghiệp vụ của bước đó (huỷ / chốt đơn / dời kho), để không mở lại đơn đã
    /// đóng hay bỏ qua bước cấp PIN, giữ ô, hoàn ưu đãi. `actorId` = admin trong JWT, ghi vào lịch sử.
    @Transactional
    public OrderResponse updateStatus(Long id, String status, Long actorId) {
        LockerOrder order = orderRepository.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("Order", id));
        String current = order.getStatus() == null ? "" : order.getStatus().toUpperCase();
        String target = status == null ? "" : status.trim().toUpperCase();
        if ("EXPIRED".equals(current)) {
            // Đồ đang ở kho: chỉ đóng qua trao trả tại quầy (đối chiếu người nhận + ảnh), xem StorageHandoverService.
            throw new BusinessException(
                    "ORDER_IN_STORAGE_HANDOVER_REQUIRED",
                    "Đồ của đơn đang ở kho — trao trả tại trang Đồ lưu kho (đối chiếu người nhận và chụp ảnh xác minh)");
        }
        Set<String> allowed = STAFF_TRANSITIONS.getOrDefault(current, Set.of());
        if (!allowed.contains(target)) {
            throw new BusinessException(
                    "ORDER_STATUS_TRANSITION_INVALID",
                    allowed.isEmpty()
                            ? "Đơn ở trạng thái " + current + " không thể đổi trạng thái thủ công"
                            : "Từ " + current + " chỉ được chuyển sang " + String.join(", ", new TreeSet<>(allowed)));
        }
        return switch (target) {
            case "CANCELED" -> cancelOrder(order, actorId, null, "Quản trị viên huỷ đơn");
            case "COMPLETED" -> checkout(order.getId(), actorId, "Order closed by admin");
            case "EXPIRED" -> startStorageRetrieval(order, actorId,
                    "Admin chuyển đơn sang lưu kho: khoá lấy hàng tại tủ, giao KTV phụ trách tủ mang đồ về quầy");
            default -> throw new IllegalStateException("Unhandled transition " + current + " -> " + target);
        };
    }

    @Transactional
    public OrderResponse confirm(Long id, Long userId) {
        LockerOrder order = find(id);
        assertOwner(order, userId);
        validateStatus(order, Set.of("INITIALIZED"));
        assertPaidBeforeDrop(order);
        if ("RENTAL".equalsIgnoreCase(order.getType())) {
            occupyBoxQuietly(order.getSendBoxId());
            order.setPickupDeadline(LocalDateTime.now().plusHours(resolveRentalDurationHours(order)));
            return transition(order, "STORING", userId, null, "Người thuê đã cất đồ; mã mở ô dùng được nhiều lần tới hết hạn thuê");
        }
        if ("SEND".equalsIgnoreCase(order.getType())
                && rules.sendConfirmRequiresOpen()
                && order.getDropOpenedAt() == null) {
            throw new BusinessException(
                    "ORDER_DROP_NOT_OPENED",
                    "Vui lòng mở ô bằng mã gửi hàng và bỏ hàng vào trước khi xác nhận.");
        }
        if ("SEND".equalsIgnoreCase(order.getType())) {
            return handoverSendOrderToReceiver(order, userId,
                    "Người gửi đã bỏ kiện; đã cấp mã nhận hàng cho người nhận " + order.getReceiverPhone());
        }
        occupyBoxQuietly(order.getSendBoxId());
        return transition(order, "STORING", userId, null, "Khách xác nhận đã bỏ đồ vào tủ");
    }

    /// Chốt bàn giao đơn gửi hàng cho người nhận: chiếm ô, cấp mã lấy hàng mới, tính hạn lấy,
    /// gửi thông báo + email kèm mã mở ô tới người nhận và chuyển đơn sang `STORING`.
    private OrderResponse handoverSendOrderToReceiver(LockerOrder order, Long actorId, String historyNote) {
        occupyBoxQuietly(order.getSendBoxId());
        // Stage 2 of the SEND flow: the drop PIN dies here, a fresh pickup PIN
        // goes to the receiver — the sender can no longer open the cell.
        order.setPinCode(generatePinCode());
        order.setPinCodeIssuedAt(LocalDateTime.now());
        if (order.getParcelDroppedAt() == null) {
            order.setParcelDroppedAt(LocalDateTime.now());
        }
        order.setPickupDeadline(LocalDateTime.now().plusHours(sendStorageHours(order)));
        notifyParcelReadyForReceiver(order);
        return transition(order, "STORING", actorId, null, historyNote);
    }

    /// iot-service báo ô vừa được mở bằng mã khi đơn còn INITIALIZED (người gửi đang bỏ
    /// hàng). Chỉ ghi lần đầu; đơn đã qua bước bỏ hàng thì bỏ qua.
    @Transactional
    public void markDropOpened(Long id) {
        LockerOrder order = find(id);
        if (!"INITIALIZED".equalsIgnoreCase(order.getStatus()) || order.getDropOpenedAt() != null) {
            return;
        }
        order.setDropOpenedAt(LocalDateTime.now());
        orderRepository.save(order);
    }

    @Transactional
    public OrderResponse createSend(SendOrderRequest request, Long userId) {
        assertLockerOpenToCustomer(request.lockerId(), userId);
        // Gửi hàng qua tủ bắt buộc có email người nhận: mã mở tủ luôn tới được người nhận (kể cả chưa có
        // tài khoản Lock.R) và người gửi gửi lại được từ chi tiết đơn khi cần.
        requireReceiverEmail(request.receiverEmail());
        // Tra tài khoản người nhận TRƯỚC khi giữ ô: gửi cho chính mình thì từ chối ngay (sau khi bỏ hàng, mã lấy
        // hàng chỉ dành cho người nhận — người gửi không xem được, không mở được ô).
        Long receiverUserId = receiverAccount(request.receiverEmail().trim(), request.receiverPhone());
        assertNotSendingToSelf(receiverUserId, userId);
        int storageHours = requestedSendHours(request.storageHours());
        Long boxId = request.boxId();
        String cellType;
        if (boxId == null) {
            // Cỡ "XL" = ô vali; các cỡ khác chọn trong ô thường (F2-G18: đơn gửi dùng được cả ô vali).
            boolean luggage = "XL".equalsIgnoreCase(request.size());
            cellType = luggage ? "XL" : "STANDARD";
            boxId = findAvailableCell(request.lockerId(), luggage ? null : request.size(), cellType);
        } else {
            // Khách chọn ô cụ thể: giá theo loại ô thật. Ô drone chỉ nhận hàng drone thả.
            cellType = actualCellType(boxId);
            if ("DRONE".equals(cellType)) {
                throw new BusinessException("DRONE_CELL_RESTRICTED", "Ô drone chỉ nhận hàng giao bằng drone");
            }
        }
        // Giá gửi hàng luôn theo cấu hình admin — không tin totalPrice client gửi lên.
        OrderResponse created = create(
                new CreateOrderRequest(
                        userId, request.lockerId(), boxId, null, null,
                        "SEND", "PARCEL",
                        null, request.receiverPhone(), request.receiverName(),
                        null, null, request.note(), null, null, null, request.promotionCode(), null, null,
                        request.pointsToUse()),
                rules.sendStoragePrice(cellType, storageHours));

        // Email người nhận ghi sau khi tạo, giống cách createRental đặt số giờ thuê:
        // CreateOrderRequest là record vị trí dùng chung cho mọi loại đơn, thêm trường
        // vào đó sẽ phải sửa mọi nơi gọi chỉ vì một loại đơn cần. Email đã kiểm bắt buộc ở đầu hàm.
        LockerOrder order = find(created.id());
        order.setReceiverEmail(request.receiverEmail().trim());
        order.setRentalDurationHours(storageHours);
        // Loại ô của đơn gửi: gia hạn giữ hàng tính giờ thêm theo đúng loại ô này.
        order.setRentalCellType("XL".equals(cellType) ? "XL" : "STANDARD");
        if (receiverUserId != null) {
            order.setReceiverId(receiverUserId);
            order.setReceiverUserId(receiverUserId);
        }
        LockerOrder saved = orderRepository.save(order);
        if (receiverUserId != null && !receiverUserId.equals(saved.getUserId())) {
            notifyQuietly(receiverUserId, "Bạn sắp nhận được một đơn hàng",
                    "Đơn " + saved.getOrderCode() + " đã được tạo. Bạn có thể theo dõi tại mục Hàng chờ nhận.",
                    "ORDER_CREATED", saved.getId());
        }
        // Đơn 0đ (mã giảm giá / điểm trừ hết) đã PAID ngay lúc tạo ⇒ báo người nhận luôn (chưa kèm mã);
        // đơn có phí đợi payment.completed (OrderPaymentEventListener). Mã mở ô chỉ cấp sau khi người gửi bỏ hàng.
        if (isOrderPaid(saved)) {
            notifyReceiverOrderPaid(saved);
        }
        return toResponse(saved);
    }

    /// Thư 1/4 cho người nhận: đơn gửi hàng vừa thanh toán xong (chưa bỏ hàng) ⇒ báo có kiện sắp tới, CHƯA kèm
    /// mã — PIN lúc này là mã bỏ hàng 1 lần của người gửi. Gửi lúc thanh toán chứ không lúc tạo: đơn bỏ dở
    /// không trả tiền tự huỷ sau vài phút, người nhận không cần biết tới.
    public void notifyReceiverOrderPaid(LockerOrder order) {
        if (!"SEND".equalsIgnoreCase(order.getType()) || !"INITIALIZED".equalsIgnoreCase(order.getStatus())) {
            return;
        }
        emailReceiverAfterCommit(order, "Bạn sắp nhận kiện hàng " + order.getOrderCode() + " qua tủ Lock.R",
                () -> receiverOrderCreatedEmailBody(order, senderName(order), pickupPlace(order), sendStorageHours(order)));
    }

    static final String PICKUP_FEE_PAID_TITLE = "Phí quá hạn đã được thanh toán";

    /// F2-G19 — phí quá hạn của đơn đang chờ lấy (không phải thuê ô) vừa được trả đủ. Người trả không phải người
    /// nhận (thường là người gửi trả thay) ⇒ báo tài khoản người nhận (cùng loại thông báo "có kiện chờ bạn", bấm mở
    /// chi tiết đơn nhận) và thư tới email người nhận khai trên đơn, để họ biết mã cũ đã mở được ô. Người nhận tự trả
    /// thì app đã báo ngay, không gửi thêm. Không bao giờ ném lỗi.
    public void notifyPickupFeePaid(LockerOrder order, Long payerId) {
        if (isRentalOrder(order) || !"STORING".equalsIgnoreCase(order.getStatus())
                || order.getExtraFee() == null || order.getExtraFee().signum() <= 0
                || order.getPickupDeadline() == null || !LocalDateTime.now().isAfter(order.getPickupDeadline())) {
            return;
        }
        Long receiver = firstNonNull(order.getReceiverUserId(), order.getReceiverId());
        if (receiver != null && receiver.equals(payerId)) {
            return;
        }
        String message = pickupFeePaidMessage(order, rules.overtimeGracePeriodMinutes());
        if (receiver != null && !receiver.equals(order.getUserId())) {
            notifyQuietly(receiver, PICKUP_FEE_PAID_TITLE, message, "ORDER_PARCEL_READY", order.getId());
        }
        if (receiver == null || !receiver.equals(order.getUserId())) {
            emailReceiverAfterCommit(order, PICKUP_FEE_PAID_TITLE + " — đơn " + order.getOrderCode(),
                    () -> "Xin chào" + (StringUtils.hasText(order.getReceiverName()) ? " " + order.getReceiverName().trim() : "")
                            + ",\n\n" + message + "\n\nLock.R");
        }
    }

    static final String STORAGE_FEE_PAID_TITLE = "Phí lưu kho đã được thanh toán";

    /// F2-G20 — đơn gửi hàng đã chuyển về quầy (EXPIRED) vừa được trả đủ phí lưu kho, bởi người nhận hoặc người
    /// gửi trả thay. Báo bên còn lại (app) để không ai trả lần hai và người nhận biết tới quầy chỉ cần đọc 4 số
    /// cuối SĐT. Người nhận chưa có tài khoản ⇒ thư tới email người nhận khai trên đơn. Không bao giờ ném lỗi.
    public void notifyStorageFeePaid(LockerOrder order, Long payerId) {
        if (!"EXPIRED".equalsIgnoreCase(order.getStatus()) || !"SEND".equalsIgnoreCase(order.getType())) {
            return;
        }
        Long receiver = firstNonNull(order.getReceiverUserId(), order.getReceiverId());
        // Đơn cũ chưa ghi giai đoạn lưu kho coi như đã ở quầy.
        boolean atCounter = order.getStorageStage() == null || STORAGE_IN_STORAGE.equals(order.getStorageStage());
        String message = storageFeePaidMessage(order, atCounter);
        if (receiver != null && !receiver.equals(payerId) && !receiver.equals(order.getUserId())) {
            notifyQuietly(receiver, STORAGE_FEE_PAID_TITLE, message, "ORDER_STORAGE_PAID", order.getId());
        }
        if (order.getUserId() != null && !order.getUserId().equals(payerId)) {
            notifyQuietly(order.getUserId(), STORAGE_FEE_PAID_TITLE, message, "ORDER_STORAGE_PAID", order.getId());
        }
        if (receiver == null && StringUtils.hasText(order.getReceiverEmail())) {
            emailReceiverAfterCommit(order, STORAGE_FEE_PAID_TITLE + " — đơn " + order.getOrderCode(),
                    () -> "Xin chào" + (StringUtils.hasText(order.getReceiverName()) ? " " + order.getReceiverName().trim() : "")
                            + ",\n\n" + message + "\n\nLock.R");
        }
    }

    static String storageFeePaidMessage(LockerOrder order, boolean atCounter) {
        return "Phí lưu kho của đơn " + order.getOrderCode() + " đã được thanh toán đủ. "
                + (atCounter
                        ? "Hàng đang ở quầy: người nhận tới quầy, đọc 4 số cuối điện thoại để nhân viên đối chiếu và trao hàng."
                        : "Hàng đang được mang về quầy; người nhận sẽ được báo khi hàng tới quầy để tới nhận.");
    }

    static String pickupFeePaidMessage(LockerOrder order, int graceMinutes) {
        String text = "Phí quá hạn của đơn " + order.getOrderCode() + " đã được thanh toán. "
                + "Bạn dùng mã lấy hàng đã nhận để mở ô.";
        return graceMinutes > 0
                ? text + " Hãy lấy hàng sớm: sau " + graceMinutes + " phút phí quá hạn sẽ tính tiếp."
                : text + " Hãy lấy hàng sớm: phí quá hạn vẫn tính tiếp tới khi lấy.";
    }

    /// Đơn thuê ô vừa thanh toán xong (chưa cất đồ) ⇒ gửi NGAY cho email tài khoản người thuê một thư đủ thông
    /// tin: tủ, ô, mã mở ô, số giờ thuê, số tiền. Khách thuê tại kiosk bằng email cần thư này để không mất mã
    /// khi rời màn hình. Tài khoản không có email (đăng nhập bằng số điện thoại) thì bỏ qua — mã xem trong app.
    /// Gửi sau commit, không bao giờ ném lỗi.
    public void notifyRenterOrderPaid(LockerOrder order) {
        if (!"RENTAL".equalsIgnoreCase(order.getType()) || !"INITIALIZED".equalsIgnoreCase(order.getStatus())
                || !StringUtils.hasText(order.getPinCode()) || order.getUserId() == null) {
            return;
        }
        Long orderId = order.getId();
        Runnable send = () -> {
            try {
                var response = userClient.getUser(order.getUserId());
                UserSummary renter = response == null ? null : response.data();
                if (renter == null || !StringUtils.hasText(renter.email())) {
                    return;
                }
                PickupPlace place = pickupPlace(order);
                int hours = resolveRentalDurationHours(order);
                String paid = formatVnd(order.getPaidAmount() != null && order.getPaidAmount().signum() > 0
                        ? order.getPaidAmount() : order.getTotalPrice());
                String name = StringUtils.hasText(renter.fullName()) ? renter.fullName().trim() : "bạn";
                String subject = "Thuê tủ thành công — mã mở ô " + order.getOrderCode();
                notificationClient.notifyGuest(new GuestNotification.Request(
                        null, renter.email().trim(), subject, "Lock.R: " + subject,
                        renterPaidEmailBody(order, name, place, hours, paid),
                        DroneDeliveryEmailTemplate.rentalPaid(name, order.getOrderCode(), order.getPinCode(),
                                renterPaidDetails(order, place, hours, paid), RENTER_PAID_FOOTER),
                        renter.language()));
            } catch (Exception ex) {
                log.warn("Could not email the renter of order {}: {}", orderId, ex.getMessage());
            }
        };
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            send.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                send.run();
            }
        });
    }

    static final String RENTER_PAID_FOOTER = "Giờ thuê bắt đầu tính khi bạn xác nhận đã cất đồ vào ô. Trong thời gian "
            + "thuê, nhập mã mở ô trên màn hình tủ để mở lại ô bao nhiêu lần cũng được. Không chia sẻ mã cho người "
            + "khác; bạn cũng xem lại mã trong mục Đơn tủ của ứng dụng Lock.R.";

    static List<DroneDeliveryEmailTemplate.Detail> renterPaidDetails(
            LockerOrder order, PickupPlace place, int hours, String paid) {
        List<DroneDeliveryEmailTemplate.Detail> details = new ArrayList<>();
        details.add(new DroneDeliveryEmailTemplate.Detail("Tủ", place.lockerName()
                + (StringUtils.hasText(place.lockerAddress()) ? " (" + place.lockerAddress() + ")" : "")));
        details.add(new DroneDeliveryEmailTemplate.Detail("Ô tủ",
                place.boxNumber() == null ? "—" : "Ô số " + place.boxNumber()));
        details.add(new DroneDeliveryEmailTemplate.Detail("Mã mở ô", order.getPinCode()));
        details.add(new DroneDeliveryEmailTemplate.Detail("Thời gian thuê", hours + " giờ"));
        details.add(new DroneDeliveryEmailTemplate.Detail("Đã thanh toán", paid));
        if (StringUtils.hasText(order.getCustomerNote())) {
            details.add(new DroneDeliveryEmailTemplate.Detail("Ghi chú", order.getCustomerNote().trim()));
        }
        return details;
    }

    static String renterPaidEmailBody(LockerOrder order, String name, PickupPlace place, int hours, String paid) {
        StringBuilder body = new StringBuilder("Xin chào ").append(name).append(",\n\n")
                .append("Bạn đã thuê ô tủ Lock.R thành công. Thông tin lượt thuê:\n\n")
                .append("Mã đơn: ").append(order.getOrderCode()).append('\n');
        for (DroneDeliveryEmailTemplate.Detail detail : renterPaidDetails(order, place, hours, paid)) {
            body.append(detail.label()).append(": ").append(detail.value()).append('\n');
        }
        return body.append('\n').append(RENTER_PAID_FOOTER).append('\n').toString();
    }

    private static String formatVnd(BigDecimal amount) {
        BigDecimal value = amount == null ? BigDecimal.ZERO : amount.setScale(0, RoundingMode.HALF_UP);
        return String.format(Locale.forLanguageTag("vi-VN"), "%,d", value.longValue()).replace(',', '.') + "đ";
    }

    static final String SEND_TO_SELF = "SEND_TO_SELF";

    /// Đơn gửi hàng phải gửi cho người khác: mã lấy hàng sinh ra lúc bỏ hàng chỉ người nhận xem được. Muốn giữ đồ
    /// cho chính mình thì dùng thuê ô.
    static void assertNotSendingToSelf(Long receiverUserId, Long senderId) {
        if (receiverUserId != null && receiverUserId.equals(senderId)) {
            throw new BusinessException(SEND_TO_SELF,
                    "Email / số điện thoại người nhận là tài khoản của chính bạn. Gửi hàng là gửi cho người khác; "
                            + "muốn giữ đồ cho mình, hãy dùng Thuê ô.");
        }
    }

    private Long receiverAccount(String email, String phone) {
        if (StringUtils.hasText(email)) {
            try {
                var response = userClient.getUserByEmail(email.trim());
                if (response != null && response.data() != null) {
                    return response.data().id();
                }
            } catch (Exception ex) {
                log.debug("Receiver email did not match an active Lock.R account");
            }
        }
        if (StringUtils.hasText(phone)) {
            try {
                var response = userClient.getUserByPhone(phone);
                return response == null || response.data() == null ? null : response.data().id();
            } catch (Exception ex) {
                log.debug("Receiver phone did not match a Lock.R account");
            }
        }
        return null;
    }

    @Transactional
    public OrderResponse createRental(RentalOrderRequest request, Long userId) {
        assertLockerOpenToCustomer(request.lockerId(), userId);
        String cellType = StringUtils.hasText(request.cellType()) ? request.cellType().toUpperCase() : "STANDARD";
        if ("DRONE".equals(cellType)) {
            throw new BusinessException("DRONE_CELL_RESTRICTED", "Drone cells cannot be rented");
        }
        assertRentalHours(request.hours(), rules.rentalMinHours(), rules.rentalMaxHours());
        Long boxId = request.boxId();
        if (boxId == null) {
            boxId = findAvailableCell(request.lockerId(), null, cellType);
        } else {
            // Khách chọn ô cụ thể: giá theo loại ô thật, không theo loại app khai.
            cellType = actualCellType(boxId);
            if ("DRONE".equals(cellType)) {
                throw new BusinessException("DRONE_CELL_RESTRICTED", "Drone cells cannot be rented");
            }
        }
        BigDecimal price = rules.rentalPrice(cellType, request.hours());
        OrderResponse created =
                create(
                        new CreateOrderRequest(
                                userId, request.lockerId(), boxId, null, null,
                                "RENTAL", "RENTAL",
                                null, null, null, null, null, request.note(), null, null, null, request.promotionCode(), null, null,
                                request.pointsToUse()),
                        price);
        LockerOrder order = find(created.id());
        order.setPickupDeadline(null);
        order.setRentalDurationHours(request.hours());
        order.setRentalCellType(cellType);
        LockerOrder saved = orderRepository.save(order);
        // Đơn 0đ (mã giảm giá / điểm trừ hết) đã PAID ngay lúc tạo; đơn có phí đợi payment.completed.
        if (isOrderPaid(saved)) {
            notifyRenterOrderPaid(saved);
        }
        return toResponse(saved);
    }

    /// Gia hạn lúc đang ở quá giờ: chốt phí các giờ đã quá (tính như thuê thêm, phần chưa thu) vào giá đơn
    /// rồi mới cộng giờ gia hạn tính từ hết các giờ đó. Không thì gia hạn tính lại từ "bây giờ" và xoá
    /// mất phần quá giờ. Phí quá giờ đã chốt thành giờ thuê nên `extraFee` về 0 cho lần quá giờ sau.
    /// Trả về mốc mới để cộng giờ gia hạn.
    private LocalDateTime settleRentalOvertime(LockerOrder order, LocalDateTime deadline, LocalDateTime now, Long userId) {
        long minutes = ChronoUnit.MINUTES.between(deadline, now);
        long overHours = (minutes + 59) / 60;
        BigDecimal charged = order.getExtraFee() == null ? BigDecimal.ZERO : order.getExtraFee();
        BigDecimal diff = rentalOvertimeFee(order, minutes).subtract(charged).max(BigDecimal.ZERO);
        if (diff.signum() > 0) {
            order.setTotalPrice(order.getTotalPrice().add(diff));
            if (order.getOriginalPrice() != null) {
                order.setOriginalPrice(order.getOriginalPrice().add(diff));
            }
            addHistory(order.getId(), order.getStatus(), order.getStatus(), userId,
                    "Chốt phí ở quá giờ " + overHours + " giờ (" + diff.toBigInteger() + " đ) trước khi gia hạn");
        }
        order.setExtraFee(BigDecimal.ZERO);
        return deadline.plusHours(overHours);
    }

    /// Loại ô thật theo locker-service. Không tra được thì không tạo đơn (không đoán giá).
    private String actualCellType(Long boxId) {
        CellDto cell;
        try {
            cell = lockerCellClient.getCell(boxId).data();
        } catch (Exception ex) {
            throw new BusinessException("BOX_NOT_AVAILABLE", "Không đọc được thông tin ô " + boxId);
        }
        if (cell == null) {
            throw new BusinessException("BOX_NOT_AVAILABLE", "Không tìm thấy ô " + boxId);
        }
        return StringUtils.hasText(cell.cellType()) ? cell.cellType().trim().toUpperCase() : "STANDARD";
    }

    @Transactional(readOnly = true)
    public DroneDeliveryOrderResponse getDroneDelivery(Long orderId, Long userId) {
        LockerOrder order = find(orderId);
        assertOwner(order, userId);
        return toDroneDeliveryResponse(order);
    }

    /// Người gửi gia hạn thời gian giữ hàng của đơn gửi hàng (trước hoặc sau khi bỏ hàng). Đơn chưa trả đồng
    /// nào ⇒ cộng thẳng vào số giờ và giá. Đơn đã trả ⇒ ghi thành lần gia hạn chờ thanh toán, chỉ cộng giờ khi
    /// tiền về ([#applyPaidSendExtension]); chưa trả thì người nhận vẫn lấy hàng theo hạn cũ.
    @Transactional
    public OrderResponse extendSend(Long id, Long userId, int hours) {
        LockerOrder order = orderRepository.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("Order", id));
        assertOwner(order, userId);
        if (!"SEND".equalsIgnoreCase(order.getType())) {
            throw new BusinessException("ORDER_STATUS_INVALID", "Chỉ đơn gửi hàng qua tủ mới gia hạn giữ hàng ở đây");
        }
        validateStatus(order, Set.of("INITIALIZED", "STORING"));
        assertNoOpenBoxIncident(order);
        assertRentalHours(hours, 1, rules.extendMaxHours());
        if (order.getPendingExtensionHours() != null && order.getPendingExtensionHours() > 0) {
            throw new BusinessException("SEND_EXTENSION_PENDING",
                    "Lần gia hạn " + order.getPendingExtensionHours() + " giờ trước chưa thanh toán. "
                            + "Thanh toán xong rồi mới gia hạn tiếp.");
        }
        int current = sendStorageHours(order);
        int max = rules.sendStorageMaxHours();
        if (current + hours > max) {
            throw new BusinessException("SEND_STORAGE_HOURS_INVALID",
                    "Tổng thời gian giữ hàng tối đa " + max + " giờ (đơn đang giữ " + current + " giờ).");
        }
        // Đơn gửi tạo trước F2-G18 không ghi loại ô ⇒ ô thường (lúc đó đơn gửi chỉ dùng ô thường).
        String cellType = order.getRentalCellType();
        BigDecimal fee = rules.sendStoragePrice(cellType, current + hours)
                .subtract(rules.sendStoragePrice(cellType, current))
                .max(BigDecimal.ZERO);
        boolean nothingPaid = paidAmountOf(order).signum() <= 0 && !isOrderPaid(order);
        if (fee.signum() > 0) {
            order.setTotalPrice(order.getTotalPrice().add(fee));
            if (order.getOriginalPrice() != null) {
                order.setOriginalPrice(order.getOriginalPrice().add(fee));
            }
        }
        String note;
        if (fee.signum() == 0 || nothingPaid) {
            applySendHours(order, hours);
            note = "Gia hạn giữ hàng thêm " + hours + " giờ";
        } else {
            order.setPendingExtensionHours(hours);
            order.setPendingExtensionFee(fee);
            order.setPaymentStatus("UNPAID");
            order.setPaidAt(null);
            note = "Gia hạn giữ hàng thêm " + hours + " giờ (" + fee.toBigInteger() + " đ) — chờ thanh toán";
        }
        LockerOrder saved = orderRepository.save(order);
        addHistory(saved.getId(), saved.getStatus(), saved.getStatus(), userId, note);
        if (saved.getPendingExtensionHours() == null) {
            notifySendExtended(saved, hours);
        }
        publishStatusChanged(saved, saved.getStatus());
        return toResponse(saved);
    }

    /// Tiền gia hạn đã về: cộng giờ vào đơn và hạn lấy hàng/hết hạn thuê, báo người dùng hạn mới.
    @Transactional
    public void applyPaidSendExtension(LockerOrder order) {
        applyPaidExtension(order);
    }

    @Transactional
    public void applyPaidExtension(LockerOrder order) {
        Integer hours = order.getPendingExtensionHours();
        if (hours == null || hours <= 0) {
            return;
        }
        order.setPendingExtensionHours(null);
        order.setPendingExtensionFee(null);
        if ("RENTAL".equalsIgnoreCase(order.getType())) {
            int previousHours = resolveRentalDurationHours(order);
            order.setRentalDurationHours(previousHours + hours);
            if (!"INITIALIZED".equalsIgnoreCase(order.getStatus())) {
                LocalDateTime now = LocalDateTime.now();
                LocalDateTime base = order.getPickupDeadline() == null ? now : order.getPickupDeadline();
                if (base.isBefore(now)) {
                    base = settleRentalOvertime(order, base, now, order.getUserId());
                }
                order.setPickupDeadline(base.plusHours(hours));
            }
            LockerOrder saved = orderRepository.save(order);
            addHistory(saved.getId(), saved.getStatus(), saved.getStatus(), saved.getUserId(),
                    "Đã thanh toán gia hạn thuê thêm " + hours + " giờ tới " + formatDeadline(saved.getPickupDeadline()));
            notifyQuietly(saved.getUserId(), "Đã gia hạn thuê ô",
                    "Đơn thuê " + saved.getOrderCode() + " được gia hạn thêm " + hours + " giờ, tới "
                            + formatDeadline(saved.getPickupDeadline()) + ".",
                    "ORDER_RENTAL_EXTENDED", saved.getId());
            publishStatusChanged(saved, saved.getStatus());
            return;
        }
        applySendHours(order, hours);
        LockerOrder saved = orderRepository.save(order);
        addHistory(saved.getId(), saved.getStatus(), saved.getStatus(), saved.getUserId(),
                "Đã thanh toán gia hạn giữ hàng thêm " + hours + " giờ");
        notifySendExtended(saved, hours);
    }

    /// Đơn kết thúc mà lần gia hạn chưa được trả: bỏ hẳn (người nhận đã lấy, hoặc đơn huỷ/hết hạn).
    private void dropPendingSendExtension(LockerOrder order, Long actorId) {
        BigDecimal fee = order.getPendingExtensionFee();
        Integer hours = order.getPendingExtensionHours();
        if (fee == null && hours == null) {
            return;
        }
        order.setPendingExtensionHours(null);
        order.setPendingExtensionFee(null);
        if (fee != null && fee.signum() > 0) {
            order.setTotalPrice(order.getTotalPrice().subtract(fee));
            if (order.getOriginalPrice() != null) {
                order.setOriginalPrice(order.getOriginalPrice().subtract(fee));
            }
        }
        if ("UNPAID".equalsIgnoreCase(order.getPaymentStatus()) && paidAmountOf(order).signum() > 0
                && paidAmountOf(order).compareTo(order.getTotalPrice()) >= 0) {
            order.setPaymentStatus("PAID");
            if (order.getPaidAt() == null) {
                order.setPaidAt(LocalDateTime.now());
            }
        }
        addHistory(order.getId(), order.getStatus(), order.getStatus(), actorId,
                "Bỏ lần gia hạn giữ hàng " + (hours == null ? "" : hours + " giờ ") + "chưa thanh toán");
    }

    /// Cộng giờ giữ hàng; hàng đã trong tủ thì dời hạn lấy (đang quá hạn thì tính từ bây giờ).
    private void applySendHours(LockerOrder order, int hours) {
        order.setRentalDurationHours(sendStorageHours(order) + hours);
        if ("STORING".equalsIgnoreCase(order.getStatus())) {
            LocalDateTime now = LocalDateTime.now();
            LocalDateTime base = order.getPickupDeadline() == null || order.getPickupDeadline().isBefore(now)
                    ? now
                    : order.getPickupDeadline();
            order.setPickupDeadline(base.plusHours(hours));
        }
    }

    /// Báo người gửi; hàng đã trong tủ thì báo cả người nhận (app nếu có tài khoản, email) hạn lấy mới.
    private void notifySendExtended(LockerOrder order, int hours) {
        boolean stored = "STORING".equalsIgnoreCase(order.getStatus()) && order.getPickupDeadline() != null;
        String until = stored ? " Hạn lấy hàng mới: " + formatDeadline(order.getPickupDeadline()) + "." : "";
        notifyQuietly(order.getUserId(), "Đã gia hạn giữ hàng",
                "Đơn " + order.getOrderCode() + " được giữ thêm " + hours + " giờ." + until,
                "ORDER_SEND_EXTENDED", order.getId());
        if (!stored) {
            return;
        }
        Long receiver = order.getReceiverUserId();
        if (receiver != null && !receiver.equals(order.getUserId())) {
            notifyQuietly(receiver, "Hạn lấy hàng được gia hạn",
                    "Đơn " + order.getOrderCode() + " được giữ thêm " + hours + " giờ." + until,
                    "ORDER_SEND_EXTENDED", order.getId());
        }
        if (StringUtils.hasText(order.getReceiverEmail())) {
            String greeting = "Xin chào"
                    + (StringUtils.hasText(order.getReceiverName()) ? " " + order.getReceiverName().trim() : "");
            emailReceiverAfterCommit(order, "Đơn " + order.getOrderCode() + " được giữ thêm " + hours + " giờ",
                    () -> greeting + ",\n\nNgười gửi đã gia hạn thời gian giữ kiện hàng " + order.getOrderCode()
                            + " trong tủ Lock.R thêm " + hours + " giờ." + until
                            + "\n\nMã mở tủ không đổi.\n\nLock.R");
        }
    }

    /// Số giờ giữ hàng khách chọn khi tạo đơn gửi: thiếu ⇒ số giờ đã gồm trong phí gửi.
    private int requestedSendHours(Integer requested) {
        int included = rules.sendPickupHours();
        if (requested == null) {
            return included;
        }
        int max = rules.sendStorageMaxHours();
        if (requested < included || requested > max) {
            throw new BusinessException("SEND_STORAGE_HOURS_INVALID",
                    "Thời gian giữ hàng phải từ " + included + " đến " + max + " giờ.");
        }
        return requested;
    }

    /// Số giờ giữ hàng của đơn gửi (tính từ lúc bỏ hàng). Đơn tạo trước khi có chọn giờ ⇒ số giờ đã gồm
    /// trong phí gửi theo cấu hình hiện tại.
    private int sendStorageHours(LockerOrder order) {
        Integer hours = order.getRentalDurationHours();
        return hours != null && hours > 0 ? hours : rules.sendPickupHours();
    }

    @Transactional
    public OrderResponse extendRental(Long id, Long userId, int hours) {
        LockerOrder order = find(id);
        assertOwner(order, userId);
        if (!"RENTAL".equalsIgnoreCase(order.getType())) {
            throw new BusinessException("ORDER_STATUS_INVALID", "Only rental orders can be extended");
        }
        validateStatus(order, Set.of("INITIALIZED", "STORING"));
        assertNoOpenBoxIncident(order);
        assertRentalHours(hours, 1, rules.extendMaxHours());
        if (order.getPendingExtensionHours() != null && order.getPendingExtensionHours() > 0) {
            throw new BusinessException("RENTAL_EXTENSION_PENDING",
                    "Lần gia hạn " + order.getPendingExtensionHours() + " giờ trước chưa thanh toán. "
                            + "Thanh toán xong rồi mới gia hạn tiếp.");
        }
        int previousHours = resolveRentalDurationHours(order);
        // Tính theo tổng giờ của cả hợp đồng để giá ngày vẫn áp khi gia hạn nối sang ngày mới.
        String cellType = cellTypeOfRental(order);
        BigDecimal extra = rules.rentalPrice(cellType, previousHours + hours)
                .subtract(rules.rentalPrice(cellType, previousHours))
                .max(BigDecimal.ZERO);
        boolean nothingPaid = paidAmountOf(order).signum() <= 0 && !isOrderPaid(order);
        if (extra.compareTo(BigDecimal.ZERO) == 0 || nothingPaid) {
            order.setRentalDurationHours(previousHours + hours);
            if (!"INITIALIZED".equalsIgnoreCase(order.getStatus())) {
                LocalDateTime now = LocalDateTime.now();
                LocalDateTime base = order.getPickupDeadline() == null ? now : order.getPickupDeadline();
                if (base.isBefore(now)) {
                    base = settleRentalOvertime(order, base, now, userId);
                }
                order.setPickupDeadline(base.plusHours(hours));
            }
            order.setTotalPrice(order.getTotalPrice().add(extra));
            if (order.getOriginalPrice() != null) {
                order.setOriginalPrice(order.getOriginalPrice().add(extra));
            }
            if (extra.compareTo(BigDecimal.ZERO) > 0) {
                order.setPaymentStatus("UNPAID");
                order.setPaidAt(null);
            }
            LockerOrder saved = orderRepository.save(order);
            addHistory(saved.getId(), saved.getStatus(), saved.getStatus(), userId,
                    "Rental extended by " + hours + "h until " + formatDeadline(saved.getPickupDeadline()));
            notifyQuietly(saved.getUserId(), "Đã gia hạn thuê ô",
                    "Đơn thuê " + saved.getOrderCode() + " được gia hạn thêm " + hours + " giờ, tới "
                            + formatDeadline(saved.getPickupDeadline()) + ".",
                    "ORDER_RENTAL_EXTENDED", saved.getId());
            publishStatusChanged(saved, saved.getStatus());
            return toResponse(saved);
        }

        // Đơn đã thanh toán: ghi nhận gia hạn chờ thanh toán, chỉ dời hạn thuê khi tiền về.
        if (!"INITIALIZED".equalsIgnoreCase(order.getStatus()) && order.getPickupDeadline() != null) {
            LocalDateTime now = LocalDateTime.now();
            if (order.getPickupDeadline().isBefore(now)) {
                long minutes = ChronoUnit.MINUTES.between(order.getPickupDeadline(), now);
                BigDecimal charged = order.getExtraFee() == null ? BigDecimal.ZERO : order.getExtraFee();
                BigDecimal overtime = rentalOvertimeFee(order, minutes);
                BigDecimal overtimeDiff = overtime.subtract(charged).max(BigDecimal.ZERO);
                if (overtimeDiff.signum() > 0) {
                    order.setExtraFee(overtime);
                    order.setTotalPrice(order.getTotalPrice().add(overtimeDiff));
                    if (order.getOriginalPrice() != null) {
                        order.setOriginalPrice(order.getOriginalPrice().add(overtimeDiff));
                    }
                }
            }
        }
        order.setPendingExtensionHours(hours);
        order.setPendingExtensionFee(extra);
        order.setTotalPrice(order.getTotalPrice().add(extra));
        if (order.getOriginalPrice() != null) {
            order.setOriginalPrice(order.getOriginalPrice().add(extra));
        }
        // `totalPrice` là tổng luỹ kế của cả hợp đồng thuê, còn `paidAmount`
        // giữ nguyên phần khách đã trả — client thu `amountDue`, tức chỉ
        // phần giờ vừa gia hạn (+ phí quá hạn nếu có).
        order.setPaymentStatus("UNPAID");
        order.setPaidAt(null);
        LockerOrder saved = orderRepository.save(order);
        addHistory(saved.getId(), saved.getStatus(), saved.getStatus(), userId,
                "Gia hạn thuê thêm " + hours + " giờ (" + extra.toBigInteger() + " đ) — chờ thanh toán");
        publishStatusChanged(saved, saved.getStatus());
        return toResponse(saved);
    }

    @Transactional
    public OrderResponse assessOvertime(Long id, Long userId) {
        LockerOrder order = find(id);
        assertOwner(order, userId);
        applyOvertimeAssessment(order, userId);
        return toResponse(order);
    }

    /// F2-G19 — người nhận đang giữ mã lấy hàng tự chốt phí quá hạn để trả trên app rồi mở ô. Trước đây chỉ chủ
    /// đơn (người gửi) gọi được, mà người gửi đơn gửi hàng đã bàn giao lại không có nút trả ⇒ kiosk bảo "thanh toán
    /// trên ứng dụng" nhưng không ai trả được. Chỉ đơn đang có hàng chờ lấy (không phải thuê ô); đơn không thuộc
    /// danh sách nhận của người gọi ⇒ 404 như chi tiết đơn nhận.
    @Transactional
    public ReceiverOrderDetailResponse assessOvertimeForReceiver(Long id, Long userId) {
        LockerOrder order = orderRepository.findById(id).orElse(null);
        if (order == null || userId == null || receiverOrderQueryService == null
                || !receiverOrderQueryService.holdsPickupCode(order, userId)) {
            throw new NotFoundException("Order", id);
        }
        if (isRentalOrder(order) || !"STORING".equalsIgnoreCase(order.getStatus())) {
            throw new BusinessException("ORDER_NOT_AWAITING_PICKUP",
                    "Đơn không còn chờ lấy hàng tại tủ nên không có phí quá hạn để trả.", HttpStatus.CONFLICT);
        }
        applyOvertimeAssessment(order, userId);
        return receiverDetail(userId, id);
    }

    /// F2-G19 — người cầm mã lấy hàng trả phí quá hạn ngay tại kiosk (không đăng nhập). iot-service đã kiểm mã
    /// đúng của đơn ở đúng tủ (kèm chống dò mã) rồi mới gọi; ở đây chỉ chốt phí như `assess-overtime`.
    @Transactional
    public KioskOvertimeResponse assessOvertimeForKiosk(Long id) {
        LockerOrder order = find(id);
        if (isRentalOrder(order) || !"STORING".equalsIgnoreCase(order.getStatus())) {
            throw new BusinessException("ORDER_NOT_AWAITING_PICKUP",
                    "Đơn không còn chờ lấy hàng tại tủ nên không có phí quá hạn để trả.", HttpStatus.CONFLICT);
        }
        applyOvertimeAssessment(order, null);
        ReceiverOrderDetailResponse.PickupCharge charge = pickupCharge(order);
        return new KioskOvertimeResponse(order.getId(), order.getOrderCode(), charge.overtimeFee(),
                charge.amountDue(), order.getPaymentStatus(), charge.accessBlockReason());
    }

    /// Chi tiết đơn nhận (`GET /api/orders/incoming/{id}`) kèm phí quá hạn, số còn phải trả và lý do mã bị chặn.
    public ReceiverOrderDetailResponse receiverDetail(Long userId, Long orderId) {
        return receiverOrderQueryService.detail(userId, orderId, this::pickupCharge);
    }

    /// Phí lấy hàng của đơn ở thời điểm đọc — cùng số và cùng luật chặn mà kiosk / Bluetooth dùng.
    ReceiverOrderDetailResponse.PickupCharge pickupCharge(LockerOrder order) {
        BigDecimal overtime = calculatePickupOvertimeFee(order);
        // F2-G20 — đơn đã chuyển về quầy: người nhận cần biết quầy nào để tới nhận (và trả phí còn thiếu ngay
        // trên app — payment-service cho người cầm đơn trả hộ như phí quá hạn F2-G19).
        StoragePlace place = "EXPIRED".equals(order.getStatus()) ? storagePlaceOf(order) : null;
        return new ReceiverOrderDetailResponse.PickupCharge(
                overtime, amountDueOf(order), OrderAccessPolicy.blockReason(order, rules, LocalDateTime.now(), overtime),
                place);
    }

    /// Cộng phí quá hạn tính tới lúc này vào đơn (đơn chuyển UNPAID, chỉ thu phần chênh lệch). `actorId` là người
    /// bấm trả — chủ đơn hoặc người nhận — ghi vào lịch sử đơn.
    private void applyOvertimeAssessment(LockerOrder order, Long userId) {
        if (OrderAccessPolicy.hasOpenBoxIncident(order)) {
            if (capOvertimeAtIncident(order)) {
                orderRepository.save(order);
            }
            return;
        }
        BigDecimal overtime = calculatePickupOvertimeFee(order);
        if (overtime.compareTo(BigDecimal.ZERO) > 0) {
            boolean droppedPending = order.getPendingExtensionHours() != null || order.getPendingExtensionFee() != null;
            dropPendingSendExtension(order, userId);
            BigDecimal currentExtra = order.getExtraFee() == null ? BigDecimal.ZERO : order.getExtraFee();
            if (currentExtra.compareTo(overtime) < 0) {
                BigDecimal diff = overtime.subtract(currentExtra);
                order.setExtraFee(overtime);
                order.setTotalPrice(order.getTotalPrice().add(diff));
                if (order.getOriginalPrice() != null) {
                    order.setOriginalPrice(order.getOriginalPrice().add(diff));
                }
                order.setPaymentStatus("UNPAID");
                order.setPaidAt(null);
                orderRepository.save(order);
                addHistory(order.getId(), order.getStatus(), order.getStatus(), userId,
                        "Assessed pickup overtime fee: " + overtime + " (added " + diff + ")");
            } else if (droppedPending) {
                orderRepository.save(order);
            }
        }
    }

    private String cellTypeOfRental(LockerOrder order) {
        if (StringUtils.hasText(order.getRentalCellType())) {
            return order.getRentalCellType();
        }
        if (order.getSendBoxId() == null) {
            return "STANDARD";
        }
        try {
            CellDto cell = lockerCellClient.getCell(order.getSendBoxId()).data();
            return cell == null || cell.cellType() == null ? "STANDARD" : cell.cellType();
        } catch (Exception ex) {
            return "STANDARD";
        }
    }

    private static void assertRentalHours(Integer hours, int min, int max) {
        if (hours == null || hours < min || hours > max) {
            throw new BusinessException(
                    "RENTAL_HOURS_OUT_OF_RANGE", "hours must be between " + min + " and " + max);
        }
    }

    /// Tủ demo đã ẩn với khách (cụm "Giả lập & demo", F3-G14) hoặc tủ chưa có KTV phụ trách (F3-G16) thì không
    /// nhận đơn mới. Không hỏi được locker-service thì cho qua — không chặn khách thật chỉ vì lỗi mạng tạm thời
    /// (giữ ô vẫn bị locker-service chặn nếu tủ đang bảo trì).
    private void assertLockerOpenToCustomer(Long lockerId, Long userId) {
        if (lockerId == null) {
            return;
        }
        Map<String, Object> data;
        try {
            ApiResponse<Map<String, Object>> res = lockerLookupClient.customerVisible(lockerId, userId);
            data = res == null || res.data() == null ? Map.of() : res.data();
        } catch (Exception ex) {
            log.warn("Cannot check customer visibility of locker {}: {}", lockerId, ex.getMessage());
            return;
        }
        if (Boolean.FALSE.equals(data.get("visible"))) {
            throw new BusinessException("LOCKER_NOT_AVAILABLE", "Tủ này hiện không nhận đơn mới");
        }
        if (Boolean.FALSE.equals(data.get("acceptingOrders"))
                && "NO_TECHNICIAN".equals(data.get("orderPauseReason"))) {
            throw new BusinessException(
                    "LOCKER_NO_TECHNICIAN", "Tủ này chưa có kỹ thuật viên phụ trách nên tạm ngưng nhận đơn mới");
        }
    }

    private Long findAvailableCell(Long lockerId, String size, String cellType) {
        try {
            CellDto cell = lockerCellClient.findAvailable(lockerId, size, cellType).data();
            if (cell == null || cell.id() == null) {
                throw new BusinessException("BOX_NOT_AVAILABLE", "No available cell of requested type");
            }
            return cell.id();
        } catch (BusinessException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new BusinessException("BOX_NOT_AVAILABLE", "No available cell of requested type");
        }
    }

    private void releaseBoxQuietly(Long boxId) {
        if (boxId == null) {
            return;
        }
        try {
            lockerClient.releaseBox(boxId);
        } catch (Exception ex) {
            log.warn("Could not release box {}: {}", boxId, ex.getMessage());
        }
    }

    /// Báo cho người nhận rằng hàng đã nằm trong tủ, kèm mã mở tủ.
    ///
    /// Ba kênh, cố ý thử CẢ BA chứ không dừng ở kênh đầu thành công — mã không tới nơi
    /// là hỏng cả lượt nhận hàng:
    /// 1. thông báo trong app, nếu số điện thoại trùng một tài khoản Lock.R;
    /// 2. SMS tới đúng số người gửi đã nhập;
    /// 3. email, nếu người gửi có nhập.
    ///
    /// Cuối cùng báo lại cho NGƯỜI GỬI đã gửi được qua kênh nào: khi không kênh nào tới
    /// nơi thì họ phải tự chuyển mã, và họ chỉ làm vậy nếu biết.
    ///
    /// `type` giữ nguyên (`ORDER_PARCEL_READY`, `ORDER_PARCEL_STORED`) vì app dựa vào nó
    /// để mở đúng màn hình; tiêu đề/nội dung viết thẳng tiếng Việt.
    private void notifyParcelReadyForReceiver(LockerOrder order) {
        PickupPlace place = pickupPlace(order);
        String deadline = formatDeadline(order.getPickupDeadline());

        boolean inAppSent = false;
        try {
            var receiver = order.getReceiverUserId() == null
                    ? null
                    : userClient.getUser(order.getReceiverUserId()).data();
            if (receiver == null && StringUtils.hasText(order.getReceiverEmail())) {
                try {
                    var byEmail = userClient.getUserByEmail(order.getReceiverEmail().trim());
                    receiver = byEmail == null ? null : byEmail.data();
                } catch (Exception ignored) {
                    // Continue with the legacy phone lookup for recipients without a matching email account.
                }
            }
            if (receiver == null && StringUtils.hasText(order.getReceiverPhone())) {
                var byPhone = userClient.getUserByPhone(order.getReceiverPhone());
                receiver = byPhone == null ? null : byPhone.data();
            }
            if (receiver != null && receiver.id() != null) {
                order.setReceiverId(receiver.id());
                order.setReceiverUserId(receiver.id());
                notificationClient.requestNotification(new NotificationRequest(
                        receiver.id(), RECEIVER_READY_TITLE, receiverReadyMessage(order, place, deadline),
                        "ORDER_PARCEL_READY", order.getId(), "ORDER"));
                inAppSent = true;
            }
        } catch (Exception ex) {
            log.info("Receiver of order {} not notified in-app: {}", order.getId(), ex.getMessage());
        }

        GuestNotification.Result guest = notifyReceiverOutOfBand(order, place, deadline);

        notifyQuietly(order.getUserId(), SENDER_STORED_TITLE,
                senderSummary(order, place, deadline, inAppSent, guest.smsSent(), guest.emailSent()),
                "ORDER_PARCEL_STORED", order.getId());
    }

    static final String RECEIVER_READY_TITLE = "Có kiện hàng đang chờ bạn";
    static final String SENDER_STORED_TITLE = "Đã gửi hàng vào tủ";
    /// Một tin SMS GSM-7 tối đa 160 ký tự; dài hơn là tách thành nhiều tin (tốn tiền hơn).
    static final int SMS_SINGLE_SEGMENT = 160;

    static String receiverReadyMessage(LockerOrder order, PickupPlace place, String deadline) {
        return "Kiện hàng " + order.getOrderCode() + " đang chờ bạn tại " + place.label() + ". "
                + "Mã mở tủ: " + order.getPinCode() + ". "
                + "Hạn lấy hàng: " + deadline + ". "
                + "Nhập mã trên màn hình tủ để mở ô và lấy hàng.";
    }

    /// Gửi mã qua SMS/email tới số và email người gửi đã nhập trên đơn.
    /// Không bao giờ ném lỗi ra ngoài: hỏng kênh nhắn tin không được làm hỏng việc bỏ hàng.
    private GuestNotification.Result notifyReceiverOutOfBand(LockerOrder order, PickupPlace place, String deadline) {
        String phone = rules.receiverNotifySms() ? order.getReceiverPhone() : null;
        String email = rules.receiverNotifyEmail() ? order.getReceiverEmail() : null;
        if (!StringUtils.hasText(phone) && !StringUtils.hasText(email)) {
            return new GuestNotification.Result(false, false, false, false);
        }

        String sms = pickupSms(order.getOrderCode(), place, order.getPinCode(), deadline);
        String emailBody = receiverEmailBody(order, senderName(order), place, deadline);

        try {
            var response = notificationClient.notifyGuest(
                    new GuestNotification.Request(phone, email, "Mã mở tủ Lock.R cho đơn "
                            + order.getOrderCode(), sms, emailBody)
                            .inLanguage(RecipientLanguage.receiver(userClient, order)));
            var result = response == null ? null : response.data();
            return result == null
                    ? new GuestNotification.Result(false, false, false, false)
                    : result;
        } catch (Exception ex) {
            log.warn("Could not send pickup code out-of-band for order {}: {}", order.getId(), ex.getMessage());
            return new GuestNotification.Result(false, false, false, false);
        }
    }

    /// Email cho người nhận. Khác SMS, email có chỗ cho tên người gửi và lời nhắn: người nhận
    /// chưa có tài khoản cần biết ai gửi để tin email này không phải lừa đảo.
    static String receiverEmailBody(LockerOrder order, String senderName, PickupPlace place, String deadline) {
        boolean hasSender = StringUtils.hasText(senderName);
        StringBuilder body = new StringBuilder("Xin chào")
                .append(StringUtils.hasText(order.getReceiverName()) ? " " + order.getReceiverName() : "")
                .append(",\n\n")
                .append(hasSender
                        ? senderName.trim() + " đã gửi cho bạn một kiện hàng trong tủ Lock.R.\n\n"
                        : "Bạn có một kiện hàng đang chờ trong tủ Lock.R.\n\n")
                .append("Mã đơn: ").append(order.getOrderCode()).append("\n");
        if (hasSender) {
            body.append("Người gửi: ").append(senderName.trim()).append("\n");
        }
        body.append("Nơi lấy: ").append(place.label()).append("\n")
                .append("Mã mở tủ: ").append(order.getPinCode()).append("\n")
                .append("Hạn lấy hàng: ").append(deadline).append("\n");
        if (StringUtils.hasText(order.getCustomerNote())) {
            body.append("Lời nhắn của người gửi: ").append(order.getCustomerNote().trim()).append("\n");
        }
        return body.append("\nNhập mã này trên màn hình tủ để mở ô và lấy hàng. ")
                .append("Không chia sẻ mã cho người khác.\n")
                .toString();
    }

    /// Tên người gửi cho email người nhận; tra không được thì email bỏ dòng này.
    private String senderName(LockerOrder order) {
        if (order.getUserId() == null) return null;
        try {
            var sender = userClient.getUser(order.getUserId());
            return sender == null || sender.data() == null ? null : sender.data().fullName();
        } catch (Exception ex) {
            log.debug("Sender of order {} not resolved for the receiver email: {}", order.getId(), ex.getMessage());
            return null;
        }
    }

    /// Tin SMS cho người nhận: tiếng Việt KHÔNG dấu (GSM-7 — 160 ký tự/tin thay vì 70),
    /// chỉ gồm mã đơn, nơi lấy, mã mở tủ, hạn lấy; không có tên/số của ai.
    ///
    /// Khuôn cố định "Lock.R: Ban co kien hang {ma don} tai {noi lay}. Ma mo tu: {PIN}.
    /// Han lay: {HH:mm dd/MM/yyyy}." — trùng template phải đăng ký nếu gửi bằng brandname.
    /// Quá 160 ký tự thì bỏ địa chỉ tủ trước, rồi mới cắt bớt tên tủ.
    static String pickupSms(String orderCode, PickupPlace place, String pin, String deadline) {
        String name = SmsText.ascii(place.lockerName());
        String address = SmsText.ascii(place.lockerAddress());
        String box = place.boxNumber() == null ? "" : ", o so " + place.boxNumber();

        String full = pickupSmsText(orderCode, name + (address.isEmpty() ? "" : " (" + address + ")") + box, pin, deadline);
        if (full.length() <= SMS_SINGLE_SEGMENT) return full;

        String noAddress = pickupSmsText(orderCode, name + box, pin, deadline);
        int overflow = noAddress.length() - SMS_SINGLE_SEGMENT;
        if (overflow <= 0) return noAddress;

        // Tên tủ quá dài: cắt bớt nhưng vẫn giữ ít nhất vài chữ đầu để người nhận nhận ra.
        int keep = Math.max(name.length() - overflow, Math.min(name.length(), 12));
        return pickupSmsText(orderCode, name.substring(0, keep).trim() + box, pin, deadline);
    }

    private static String pickupSmsText(String orderCode, String where, String pin, String deadline) {
        return "Lock.R: Ban co kien hang " + orderCode + " tai " + where
                + ". Ma mo tu: " + pin + ". Han lay: " + SmsText.ascii(deadline) + ".";
    }

    /// Câu báo cho người gửi, nói thẳng người nhận đã nhận được mã qua kênh nào chưa. Không kèm mã: mã lấy hàng
    /// chỉ dành cho người nhận.
    static String senderSummary(LockerOrder order, PickupPlace place, String deadline,
                                boolean inAppSent, boolean smsSent, boolean emailSent) {
        String base = "Kiện hàng " + order.getOrderCode() + " đã được cất tại " + place.label() + ". "
                + "Người nhận " + order.getReceiverPhone() + " lấy hàng bằng mã mở tủ Lock.R gửi riêng cho họ"
                + " trước " + deadline + ". ";

        List<String> channels = new ArrayList<>();
        if (inAppSent) channels.add("thông báo trong ứng dụng Lock.R");
        if (smsSent) channels.add("SMS");
        if (emailSent) channels.add("email");

        return base + (channels.isEmpty()
                ? "Lock.R CHƯA gửi được mã tới người nhận (qua ứng dụng, SMS hay email). "
                        + "Hãy mở đơn, kiểm tra email người nhận rồi bấm \"Gửi lại thông tin cho người nhận\"."
                : "Mã mở tủ đã được gửi tới người nhận qua " + String.join(", ", channels) + ".");
    }

    /// Nơi lấy hàng: tên + địa chỉ tủ và số ô — tra MỘT lần cho cả thông báo trong app,
    /// SMS và email. Tra không được thì rơi về `tủ #<id>`; "locker 7" không giúp ai tìm tủ.
    record PickupPlace(String lockerName, String lockerAddress, Integer boxNumber) {

        /// `Tủ Thư viện (Toà Alpha), ô số 4` — có dấu, dùng cho app và email.
        String label() {
            StringBuilder label = new StringBuilder(lockerName);
            if (StringUtils.hasText(lockerAddress)) label.append(" (").append(lockerAddress).append(')');
            if (boxNumber != null) label.append(", ô số ").append(boxNumber);
            return label.toString();
        }
    }

    private PickupPlace pickupPlace(LockerOrder order) {
        LockerInfo locker = lockerInfo(order.getLockerId());
        String name = locker != null && StringUtils.hasText(locker.name())
                ? locker.name().trim()
                : order.getLockerId() == null ? "tủ Lock.R" : "tủ #" + order.getLockerId();
        String address = locker != null && StringUtils.hasText(locker.address()) ? locker.address().trim() : null;
        return new PickupPlace(name, address, boxNumber(activeBoxId(order)));
    }

    private Integer boxNumber(Long boxId) {
        if (boxId == null) return null;
        try {
            var response = lockerClient.getBox(boxId);
            var box = response == null ? null : response.data();
            return box == null ? null : box.boxNumber();
        } catch (Exception ex) {
            log.debug("Box {} lookup failed while composing pickup message: {}", boxId, ex.getMessage());
            return null;
        }
    }

    private LockerInfo lockerInfo(Long lockerId) {
        if (lockerId == null) return null;
        try {
            var response = lockerLookupClient.getLockers(List.of(lockerId));
            var lockers = response == null ? null : response.data();
            return lockers == null || lockers.isEmpty() ? null : lockers.get(0);
        } catch (Exception ex) {
            log.debug("Locker {} lookup failed while composing pickup message: {}", lockerId, ex.getMessage());
            return null;
        }
    }

    /// Tên + địa chỉ tủ nếu tra cứu được, ngược lại rơi về mã tủ. Người nhận cần biết
    /// đi đâu, "locker 7" thì không giúp được gì.
    private String lockerLabel(Long lockerId) {
        if (lockerId == null) return "tủ Lock.R";
        LockerInfo locker = lockerInfo(lockerId);
        if (locker == null) return "tủ #" + lockerId;
        String name = StringUtils.hasText(locker.name()) ? locker.name() : "tủ #" + lockerId;
        return StringUtils.hasText(locker.address()) ? name + " (" + locker.address() + ")" : name;
    }

    /// Cột thời gian trong DB ghi theo múi giờ JVM (UTC trên container) nhưng người nhận
    /// đọc giờ Việt Nam — đổi qua {@link BusinessTime} như các báo cáo admin.
    private static final DateTimeFormatter PICKUP_DEADLINE_FORMAT = DateTimeFormatter.ofPattern("HH:mm dd/MM/yyyy");

    private BusinessTime time = BusinessTime.system();

    void setTime(BusinessTime time) {
        this.time = time;
    }

    String formatDeadline(LocalDateTime deadline) {
        if (deadline == null) return "chưa xác định";
        return PICKUP_DEADLINE_FORMAT.format(
                deadline.atZone(time.storageZone()).withZoneSameInstant(time.businessZone()));
    }

    private void notifyQuietly(Long userId, String title, String message, String type, Long orderId) {
        try {
            notificationClient.requestNotification(new NotificationRequest(userId, title, message, type, orderId, "ORDER"));
        } catch (Exception ex) {
            log.warn("Could not notify user {} for order {}: {}", userId, orderId, ex.getMessage());
        }
    }

    // Laundry lifecycle (collect/updateWeight/process/ready/returnOrder) đã gỡ
    // 2026-07-03 — dự án chỉ còn SEND/RENTAL. Trạng thái cũ COLLECTED/PROCESSING/
    // READY/RETURNED vẫn được chấp nhận ở complete()/checkout() cho dữ liệu lịch sử.

    // EXPIRED: đồ đã dời vào kho (G3) — nhân viên trao trả tại quầy và chốt đơn
    // qua checkout; ô đã được nhả từ lúc expire nên releaseBoxes dưới đây no-op.
    @Transactional
    public OrderResponse checkout(Long id, Long staffId, String note) {
        LockerOrder order = find(id);
        validateStatus(order, Set.of("READY", "RETURNED", "STORING", "EXPIRED"));
        releaseBoxes(order);
        order.setCompletedAt(LocalDateTime.now());
        order.setPinCode(null);
        return transition(order, "COMPLETED", staffId, order.getReceiveBoxId(),
                StringUtils.hasText(note) ? note : "Nhân viên đã kết thúc đơn");
    }

    @Transactional
    public OrderResponse complete(Long id, Long userId) {
        LockerOrder order = find(id);
        assertOwnerOrReceiver(order, userId);
        assertNotInStorage(order);
        validateStatus(order, Set.of("STORING", "RETURNED"));
        assertSenderDoesNotCompleteHandedOverParcel(order, userId);
        return finishPickup(order, userId);
    }

    /// Tủ vừa mở ô lấy hàng bằng mã / quyền của đơn (kiosk, Bluetooth, tem QR — iot-service đã xác thực và thấy
    /// ô mở thật) ⇒ chốt đơn thay người nhận. Không qua [#assertSenderDoesNotCompleteHandedOverParcel]: chặn đó
    /// dành cho người gửi tự bấm "đã lấy" trên app, còn ở đây người cầm mã đã mở ô lấy hàng — trước đây
    /// iot-service gọi [#complete] bằng tài khoản người gửi nên đơn gửi hàng lấy ở tủ bị kẹt "Đang trong tủ".
    @Transactional
    public OrderResponse completeAfterLockerPickup(Long id) {
        LockerOrder order = find(id);
        assertNotInStorage(order);
        validateStatus(order, Set.of("STORING", "RETURNED"));
        if ("RENTAL".equalsIgnoreCase(order.getType())) {
            // Thuê ô dùng mã nhiều lần tới hạn — mở lại ô không kết thúc lượt thuê (chỉ pickup-storage).
            throw new BusinessException("ORDER_STATUS_INVALID", "Order status does not allow this action");
        }
        return finishPickup(order, null);
    }

    private OrderResponse finishPickup(LockerOrder order, Long actorId) {
        // Đồ còn kẹt trong ô hỏng: tự bấm "đã lấy đồ" sẽ đóng đơn và nhả ô (cấp cho khách khác)
        // trong khi đồ vẫn bên trong. KTV kết thúc bằng bàn giao trực tiếp / chuyển ô. Ô mới chờ KTV kiểm tra
        // thì khách vẫn lấy đồ được (phí dừng ở mốc báo).
        assertNoBlockingBoxIncident(order);
        BigDecimal overtime = calculatePickupOvertimeFee(order);
        if (overtime.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal currentExtra = order.getExtraFee() == null ? BigDecimal.ZERO : order.getExtraFee();
            if (currentExtra.compareTo(overtime) < 0) {
                BigDecimal diff = overtime.subtract(currentExtra);
                order.setExtraFee(overtime);
                order.setTotalPrice(order.getTotalPrice().add(diff));
                if (order.getOriginalPrice() != null) {
                    order.setOriginalPrice(order.getOriginalPrice().add(diff));
                }
                order.setPaymentStatus("UNPAID");
                order.setPaidAt(null);
            }
        }
        assertPaidBeforePickup(order);
        releaseBoxes(order);
        order.setCompletedAt(LocalDateTime.now());
        order.setPinCode(null);
        return transition(order, "COMPLETED", actorId, order.getReceiveBoxId(), "Người nhận đã lấy hàng khỏi tủ");
    }

    @Transactional
    public OrderResponse cancel(Long id, Integer reason, Long userId) {
        // Khoá đơn: huỷ và đội bay tiếp nhận (accept cũng khoá) không được chạy xen, nếu
        // không đơn thành CANCELED trong khi nhiệm vụ vừa tạo vẫn giữ drone.
        LockerOrder order = orderRepository.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("Order", id));
        assertOwner(order, userId);
        if (!CANCELABLE.contains(order.getStatus())) {
            throw new BusinessException("ORDER_STATUS_INVALID", "Order cannot be canceled at this status");
        }
        String cancelNote = reason != null
                ? "Khách hàng chủ động huỷ đơn: " + DroneFailureReasons.cancelLabel(reason)
                : "Khách hàng chủ động huỷ đơn";
        return cancelOrder(order, userId, reason, cancelNote);
    }

    /// Đường huỷ chung cho khách và admin: chặn đơn drone kiện đã rời tay khách, xoá PIN,
    /// giữ ô gửi đang chứa kiện drone, hoàn ưu đãi (trong [transition]).
    private OrderResponse cancelOrder(LockerOrder order, Long actorId, Integer reason, String note) {
        assertDroneCancelable(order);
        order.setCancelReason(reason);
        order.setPinCode(null);
        // Đơn drone đã bỏ kiện vào ô gửi: giữ ô đó tới khi đội bay xác nhận đã trả kiện
        // (DroneParcelService.confirmReturn), nếu không ô được cấp lại khi kiện còn bên trong.
        Long heldSourceBoxId = order.getParcelDroppedAt() != null ? order.getSourceBoxId() : null;
        order.setSourceBoxId(heldSourceBoxId == null ? order.getSourceBoxId() : null);
        releaseBoxes(order);
        if (heldSourceBoxId != null) {
            order.setSourceBoxId(heldSourceBoxId);
        }
        return transition(order, "CANCELED", actorId, null, note);
    }

    @Transactional
    public OrderResponse resetPin(Long id, Long userId) {
        LockerOrder order = find(id);
        boolean isSend = "SEND".equalsIgnoreCase(order.getType());
        boolean isDrone = "DRONE_DELIVERY".equalsIgnoreCase(order.getType());
        boolean handedOverToReceiver = (isSend && "STORING".equalsIgnoreCase(order.getStatus())) || isDrone;
        boolean selfDroneRecipient = isDrone
                && userId != null
                && userId.equals(order.getUserId())
                && !StringUtils.hasText(order.getDelegatePhone())
                && (userId.equals(order.getReceiverUserId()) || userId.equals(order.getReceiverId()));
        if (handedOverToReceiver) {
            // Đơn gửi đã bỏ vào tủ hoặc đơn drone giao nhận tại tủ: chỉ người nhận (hoặc người lấy hộ, hoặc
            // chủ đơn drone tự gửi cho mình) mới được đổi PIN nhận hàng.
            if (!holdsReceiverPickupCode(order, userId) && !selfDroneRecipient) {
                throw new BusinessException(
                        "ORDER_FORBIDDEN",
                        "Chỉ người nhận mới có thể đổi mã PIN của đơn này",
                        HttpStatus.FORBIDDEN);
            }
        } else {
            assertOwner(order, userId);
        }
        // Chỉ đổi khi mã còn dùng được: đơn chưa đóng, đang có PIN, đơn drone đã vào ô nhận (READY_FOR_PICKUP),
        // và không bị khoá bởi sự cố ô.
        validateStatus(order, PIN_RESETTABLE);
        if (!StringUtils.hasText(order.getPinCode())
                || (isDrone && (!"STORING".equalsIgnoreCase(order.getStatus())
                        || !"READY_FOR_PICKUP".equalsIgnoreCase(order.getDeliveryStage())))) {
            throw new BusinessException("ORDER_PIN_RESET_INVALID", "Đơn này không có mã PIN để đổi");
        }
        assertNoBlockingBoxIncident(order);
        String previousPin = order.getPinCode();
        String newPin;
        do {
            newPin = generatePinCode();
        } while (newPin.equals(previousPin));
        order.setPinCode(newPin);
        order.setPinCodeIssuedAt(LocalDateTime.now());
        LockerOrder saved = orderRepository.save(order);
        // Thư 3/4: hàng đã trong tủ thì mã người nhận đang giữ vừa hết hiệu lực — gửi mã mới cho họ. Đơn đã ủy
        // quyền thì mã thuộc người lấy hộ, không gửi cho người nhận.
        if (handedOverToReceiver && !StringUtils.hasText(saved.getDelegatePhone())) {
            emailReceiverAfterCommit(saved, "Mã mở tủ mới cho đơn " + saved.getOrderCode(),
                    () -> receiverEmailBody(saved, senderName(saved), pickupPlace(saved),
                            formatDeadline(saved.getPickupDeadline())));
        }
        return toResponse(saved);
    }

    private boolean holdsReceiverPickupCode(LockerOrder order, Long userId) {
        if (order == null || userId == null) {
            return false;
        }
        if (receiverOrderQueryService != null) {
            return receiverOrderQueryService.holdsPickupCode(order, userId);
        }
        return !userId.equals(order.getUserId())
                && !StringUtils.hasText(order.getDelegatePhone())
                && (userId.equals(order.getReceiverUserId()) || userId.equals(order.getReceiverId()));
    }

    /// Người gửi đơn gửi hàng bấm "Gửi lại thông tin cho người nhận" (có thể kèm email mới): gửi lại thư tới
    /// email người nhận. Đã trả tiền, chưa bỏ hàng ⇒ thư báo có đơn sắp tới (không kèm mã); đã vào tủ ⇒ thư kèm
    /// mã mở tủ + hạn lấy; chưa trả tiền ⇒ chỉ lưu email (`sentAt` null). Mỗi đơn gửi lại tối đa một lần mỗi
    /// [#RECEIVER_EMAIL_COOLDOWN].
    @Transactional
    public ReceiverOrderEmailResponse sendReceiverEmail(Long id, Long userId, String email) {
        LockerOrder order = find(id);
        assertOwner(order, userId);
        boolean isSend = "SEND".equalsIgnoreCase(order.getType());
        boolean isDrone = "DRONE_DELIVERY".equalsIgnoreCase(order.getType());
        if (!isSend && !isDrone) {
            throw new BusinessException("ORDER_TYPE_INVALID", "Chỉ đơn gửi hàng mới gửi mã cho người nhận qua email");
        }
        validateStatus(order, isDrone
                ? Set.of("AWAITING_DISPATCH", "ACCEPTED", "IN_TRANSIT", "STORING", "RETURNED")
                : PIN_RESETTABLE);
        if (StringUtils.hasText(order.getDelegatePhone())) {
            throw new BusinessException("ORDER_DELEGATED",
                    "Đơn đã ủy quyền lấy hộ — mã mới thuộc về người lấy hộ, không gửi cho email người nhận.");
        }
        if (StringUtils.hasText(email)) {
            String trimmed = requireReceiverEmail(email);
            if (!trimmed.equalsIgnoreCase(String.valueOf(order.getReceiverEmail()))) {
                if (isSend) {
                    // Thư người nhận kèm mã lấy hàng: không cho đổi sang email tài khoản của chính người gửi.
                    assertNotSendingToSelf(receiverAccount(trimmed, null), order.getUserId());
                }
                String previous = order.getReceiverEmail();
                order.setReceiverEmail(trimmed);
                orderRepository.save(order);
                addHistory(order.getId(), order.getStatus(), order.getStatus(), userId,
                        (previous == null ? "Thêm" : "Đổi") + " email người nhận: "
                                + DroneMissionProgressService.maskEmail(trimmed) + ".");
            }
        }
        if (!StringUtils.hasText(order.getReceiverEmail())) {
            throw new BusinessException("RECEIVER_EMAIL_MISSING", "Đơn chưa có email người nhận. Nhập email rồi gửi lại.");
        }
        String masked = DroneMissionProgressService.maskEmail(order.getReceiverEmail());
        boolean ready = ("STORING".equalsIgnoreCase(order.getStatus()) || "RETURNED".equalsIgnoreCase(order.getStatus()))
                && StringUtils.hasText(order.getPinCode())
                && (!isDrone || "RETURNED".equalsIgnoreCase(order.getStatus())
                        || "READY_FOR_PICKUP".equalsIgnoreCase(order.getDeliveryStage()));
        // Chưa thanh toán ⇒ người nhận chưa được báo (thư 1 đi lúc thanh toán): chỉ lưu email.
        if (!ready && !isOrderPaid(order)) {
            return new ReceiverOrderEmailResponse(masked, false, null);
        }

        Instant now = Instant.now();
        Instant previous = receiverEmailSentAt.get(order.getId());
        if (previous != null && previous.plus(RECEIVER_EMAIL_COOLDOWN).isAfter(now)) {
            long wait = Duration.between(now, previous.plus(RECEIVER_EMAIL_COOLDOWN)).toSeconds() + 1;
            throw new BusinessException("RECEIVER_EMAIL_TOO_SOON",
                    "Vừa gửi email cho đơn này. Thử lại sau " + wait + " giây.", HttpStatus.TOO_MANY_REQUESTS);
        }
        PickupPlace place = pickupPlace(order);
        String subject = ready
                ? "Mã mở tủ Lock.R cho đơn " + order.getOrderCode()
                : "Bạn sắp nhận kiện hàng " + order.getOrderCode() + " qua tủ Lock.R";
        String body = ready
                ? receiverEmailBody(order, senderName(order), place, formatDeadline(order.getPickupDeadline()))
                : receiverOrderCreatedEmailBody(order, senderName(order), place,
                        isDrone ? rules.dronePickupHours() : sendStorageHours(order));
        boolean sent;
        try {
            var response = notificationClient.notifyGuest(
                    new GuestNotification.Request(null, order.getReceiverEmail(), subject, "Lock.R: " + subject, body)
                            .inLanguage(RecipientLanguage.receiver(userClient, order)));
            var result = response == null ? null : response.data();
            sent = result != null && result.emailSent();
        } catch (Exception ex) {
            log.warn("Could not resend pickup code of order {} by email: {}", order.getId(), ex.getMessage());
            sent = false;
        }
        if (!sent) {
            throw new BusinessException("RECEIVER_EMAIL_FAILED",
                    "Chưa gửi được email lúc này. Thử lại sau ít phút.", HttpStatus.SERVICE_UNAVAILABLE);
        }
        receiverEmailSentAt.put(order.getId(), now);
        addHistory(order.getId(), order.getStatus(), order.getStatus(), userId,
                (ready ? "Người gửi gửi lại mã mở tủ tới email người nhận " : "Người gửi gửi lại thông tin đơn tới email người nhận ")
                        + masked + ".");
        return new ReceiverOrderEmailResponse(masked, ready, LocalDateTime.now());
    }

    /// Thư tự động cho người nhận đơn gửi hàng (ngoài thư có mã lúc bỏ hàng — xem [#notifyParcelReadyForReceiver]).
    /// Gửi SAU commit để đơn bị rollback không sinh thư; dựng nội dung lúc gửi (tra tên người gửi, tủ qua mạng).
    /// Không bao giờ ném lỗi: thư hỏng không được làm hỏng thao tác trên đơn.
    private void emailReceiverAfterCommit(LockerOrder order, String subject, java.util.function.Supplier<String> body) {
        if (!rules.receiverNotifyEmail() || !StringUtils.hasText(order.getReceiverEmail())) {
            return;
        }
        String email = order.getReceiverEmail().trim();
        Long orderId = order.getId();
        Runnable send = () -> {
            try {
                notificationClient.notifyGuest(
                        new GuestNotification.Request(null, email, subject, "Lock.R: " + subject, body.get())
                                .inLanguage(RecipientLanguage.receiver(userClient, order)));
            } catch (Exception ex) {
                log.warn("Could not email the receiver of order {}: {}", orderId, ex.getMessage());
            }
        };
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            send.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                send.run();
            }
        });
    }

    /// Thư lúc tạo đơn gửi hàng: ai gửi, gửi tới tủ nào, và mã sẽ tới khi hàng vào tủ. Không có mã mở tủ.
    static String receiverOrderCreatedEmailBody(LockerOrder order, String senderName, PickupPlace place, int pickupHours) {
        boolean hasSender = StringUtils.hasText(senderName);
        StringBuilder body = new StringBuilder("Xin chào")
                .append(StringUtils.hasText(order.getReceiverName()) ? " " + order.getReceiverName().trim() : "")
                .append(",\n\n")
                .append(hasSender ? senderName.trim() : "Một người dùng Lock.R")
                .append(" vừa tạo đơn gửi cho bạn một kiện hàng qua tủ Lock.R.\n\n")
                .append("Mã đơn: ").append(order.getOrderCode()).append("\n");
        if (hasSender) {
            body.append("Người gửi: ").append(senderName.trim()).append("\n");
        }
        body.append("Nơi lấy: ").append(place.label()).append("\n");
        if (StringUtils.hasText(order.getCustomerNote())) {
            body.append("Lời nhắn của người gửi: ").append(order.getCustomerNote().trim()).append("\n");
        }
        return body.append("\nKhi người gửi bỏ hàng vào tủ, Lock.R sẽ gửi email kèm mã mở tủ. ")
                .append("Bạn có ").append(pickupHours).append(" giờ để lấy hàng kể từ lúc đó.\n")
                .append("Bạn chưa cần tới tủ ngay bây giờ.\n")
                .toString();
    }

    /// Thư khi đơn gửi hàng bị huỷ trước lúc bỏ hàng — người nhận đã được báo có đơn ở thư lúc tạo.
    static String receiverOrderCanceledEmailBody(LockerOrder order, String senderName) {
        return "Xin chào" + (StringUtils.hasText(order.getReceiverName()) ? " " + order.getReceiverName().trim() : "")
                + ",\n\nĐơn " + order.getOrderCode()
                + (StringUtils.hasText(senderName) ? " mà " + senderName.trim() + " định gửi cho bạn" : " gửi cho bạn")
                + " qua tủ Lock.R đã bị hủy trước khi hàng được bỏ vào tủ.\n\n"
                + "Bạn không cần tới tủ lấy hàng. Nếu cần, hãy liên hệ trực tiếp với người gửi.\n";
    }

    static final Duration RECEIVER_EMAIL_COOLDOWN = Duration.ofSeconds(60);
    private static final Pattern RECEIVER_EMAIL = Pattern.compile("^[^@\\s]+@[^@\\s]+\\.[^@\\s]{2,}$");
    private final Map<Long, Instant> receiverEmailSentAt = new ConcurrentHashMap<>();

    /// Email người nhận bắt buộc và đúng dạng; trả email đã cắt khoảng trắng.
    static String requireReceiverEmail(String email) {
        String trimmed = email == null ? "" : email.trim();
        if (trimmed.isEmpty()) {
            throw new BusinessException("RECEIVER_EMAIL_REQUIRED",
                    "Nhập email người nhận để Lock.R gửi mã mở tủ cho họ.");
        }
        if (trimmed.length() > 255 || !RECEIVER_EMAIL.matcher(trimmed).matches()) {
            throw new BusinessException("RECEIVER_EMAIL_INVALID", "Email người nhận không hợp lệ.");
        }
        return trimmed;
    }

    @Transactional
    public OrderResponse pickupStorage(Long id, Long userId) {
        LockerOrder order = find(id);
        assertOwner(order, userId);
        boolean storageLike =
                "STORAGE".equalsIgnoreCase(order.getType())
                        || "STORAGE".equalsIgnoreCase(order.getServiceCategory())
                        || "RENTAL".equalsIgnoreCase(order.getType())
                        || "RENTAL".equalsIgnoreCase(order.getServiceCategory());
        if (!storageLike) {
            throw new BusinessException("ORDER_STATUS_INVALID", "Only storage/rental orders can use pickup-storage");
        }
        assertNotInStorage(order);
        validateStatus(order,
                "RENTAL".equalsIgnoreCase(order.getType()) || "RENTAL".equalsIgnoreCase(order.getServiceCategory())
                        ? Set.of("STORING", "RETURNED")
                        : Set.of("STORING", "INITIALIZED", "RETURNED"));
        // Như complete: kết thúc thuê lúc đồ còn kẹt sẽ nhả ô có đồ bên trong.
        assertNoBlockingBoxIncident(order);
        dropPendingSendExtension(order, userId);
        BigDecimal overtime = calculatePickupOvertimeFee(order);
        if (overtime.compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal currentExtra = order.getExtraFee() == null ? BigDecimal.ZERO : order.getExtraFee();
            if (currentExtra.compareTo(overtime) < 0) {
                BigDecimal diff = overtime.subtract(currentExtra);
                order.setExtraFee(overtime);
                order.setTotalPrice(order.getTotalPrice().add(diff));
                if (order.getOriginalPrice() != null) {
                    order.setOriginalPrice(order.getOriginalPrice().add(diff));
                }
                order.setPaymentStatus("UNPAID");
                order.setPaidAt(null);
            }
        }
        assertPaidBeforeStorageCompletion(order);
        releaseBoxes(order);
        order.setCompletedAt(LocalDateTime.now());
        order.setPinCode(null);
        return transition(order, "COMPLETED", userId, order.getReceiveBoxId(),
                "RENTAL".equalsIgnoreCase(order.getType()) ? "Kết thúc thuê, đã nhả ô" : "Đã lấy đồ gửi giữ");
    }

    @Transactional
    public OrderResponse reportBoxFault(Long id, Long userId, String reason) {
        return reportBoxFault(id, userId, reason, null);
    }

    /// `attachments`: ảnh hiện trường khách đã upload lên Cloudinary; locker-service tự xác minh.
    @Transactional
    public OrderResponse reportBoxFault(Long id, Long userId, String reason, List<Object> attachments) {
        LockerOrder order = find(id);
        assertOwner(order, userId);
        validateStatus(order, Set.of("INITIALIZED", "STORING", "RETURNED"));
        Long boxId = activeBoxId(order);
        if (boxId == null) {
            throw new BusinessException("BOX_NOT_FOUND", "Order has no active box to report");
        }
        boolean confirmedFault;
        try {
            Map<String, Object> body = new HashMap<>();
            if (reason != null && !reason.isBlank()) {
                body.put("reason", reason);
            }
            if (attachments != null && !attachments.isEmpty()) {
                body.put("attachments", attachments);
            }
            if (order.getId() != null) {
                body.put("orderId", order.getId());
            }
            if (order.getOrderCode() != null && !order.getOrderCode().isBlank()) {
                body.put("orderCode", order.getOrderCode());
            }
            var cell = lockerClient.reportFault(boxId, body, userId);
            // Khách báo ⇒ ô chờ KTV kiểm tra (PENDING_CHECK), chủ đồ vẫn mở được. Ô đã được xác nhận hỏng
            // (FAULT) từ trước thì khoá mở ô như cũ.
            Object status = cell == null || cell.data() == null ? null : cell.data().get("status");
            confirmedFault = "FAULT".equalsIgnoreCase(String.valueOf(status));
        } catch (Exception ex) {
            throw unwrapDownstreamError(ex, "BOX_FAULT_REPORT_FAILED", "Could not report fault for box " + boxId);
        }
        String trimmedReason = StringUtils.hasText(reason) ? reason.trim() : null;
        if (shouldAutoCancelAfterFault(order)) {
            order.setCancelReason(null);
            order.setPinCode(null);
            releaseBoxes(order);
            String cancelNote = "Hệ thống tự huỷ do lỗi ô tủ kiosk"
                    + (trimmedReason != null ? ": " + trimmedReason : "");
            return transition(order, "CANCELED", userId, null, cancelNote);
        }
        String faultNote = "Khách báo sự cố ô tủ kiosk"
                + (trimmedReason != null ? ": " + trimmedReason : "");
        addHistory(order.getId(), order.getStatus(), order.getStatus(), userId, faultNote);
        openBoxIncident(order, LocalDateTime.now(), confirmedFault);
        return toResponse(order);
    }

    /// locker-service báo ô có hàng của đơn bị báo sự cố qua đường khác (màn "Báo sự cố" của tủ, KTV, tủ báo
    /// kẹt khoá, KTV xác nhận khoá ô) hoặc lần quét định kỳ. Gọi lặp an toàn. `notice` null (bản cũ) ⇒ coi như
    /// sự cố đã xác nhận, mốc là bây giờ.
    @Transactional
    public OrderResponse boxIncidentOpened(Long orderId, BoxIncidentNotice notice) {
        LockerOrder order = find(orderId);
        boolean confirmed = notice == null || !Boolean.FALSE.equals(notice.confirmed());
        Long reporter = notice == null ? null : notice.reporterUserId();
        if (!confirmed && reporter != null
                && !reporter.equals(order.getUserId())
                && !reporter.equals(order.getReceiverId())
                && !reporter.equals(order.getReceiverUserId())) {
            // Người khác báo ô đang chứa đồ của đơn này: chờ KTV xác nhận rồi mới đụng tới đơn.
            return toResponse(order);
        }
        openBoxIncident(order, notice == null ? null : notice.reportedAt(), confirmed);
        if (confirmed && "INITIALIZED".equalsIgnoreCase(order.getStatus())) {
            boolean alreadyLogged = historyRepository.findByOrderIdOrderByCreatedAtAscIdAsc(orderId).stream()
                    .anyMatch(h -> h.getNote() != null && h.getNote().toLowerCase().contains("sự cố ô"));
            if (!alreadyLogged) {
                addHistory(order.getId(), order.getStatus(), order.getStatus(), reporter,
                        "Hệ thống/Kiosk ghi nhận sự cố ô tủ khi mở ô");
            }
        }
        return toResponse(order);
    }

    @Transactional
    public OrderResponse boxIncidentOpened(Long orderId) {
        return boxIncidentOpened(orderId, null);
    }

    /// Đơn đang có hàng mà ô bị báo sự cố: dừng phí quá giờ từ lúc báo (`reportedAt`, mặc định bây giờ).
    /// `blocksAccess` (sự cố đã xác nhận) ⇒ chặn thu tiền / mở ô bằng mã tới khi KTV xử lý; chưa xác nhận thì
    /// chủ đồ vẫn mở ô được. Gọi lại với mốc sớm hơn (phiếu có từ trước lần đầu đơn được báo) ⇒ dời mốc về
    /// đúng lúc báo và trả phần phí đã tính sau mốc đó. Đơn chưa có hàng thì thôi.
    private void openBoxIncident(LockerOrder order, LocalDateTime reportedAt, boolean blocksAccess) {
        if (!("STORING".equalsIgnoreCase(order.getStatus()) || "RETURNED".equalsIgnoreCase(order.getStatus()))) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime at = reportedAt == null || reportedAt.isAfter(now) ? now : reportedAt;
        // Phiếu có từ trước khi đơn giữ ô này: phí của đơn chỉ dừng từ lúc đơn được tạo.
        if (order.getCreatedAt() != null && at.isBefore(order.getCreatedAt())) {
            at = order.getCreatedAt();
        }
        boolean opened = order.getBoxIncidentOpenedAt() == null;
        boolean movedEarlier = !opened && at.isBefore(order.getBoxIncidentOpenedAt());
        boolean newlyBlocked = blocksAccess && !order.isBoxIncidentBlocksAccess();
        if (!opened && !movedEarlier && !newlyBlocked) {
            return;
        }
        if (opened || movedEarlier) {
            order.setBoxIncidentOpenedAt(at);
        }
        if (blocksAccess) {
            order.setBoxIncidentBlocksAccess(true);
        }
        capOvertimeAtIncident(order);
        orderRepository.save(order);
        if (opened) {
            addHistory(order.getId(), order.getStatus(), order.getStatus(), null,
                    OrderDetailViews.NOTE_BOX_INCIDENT_OPENED);
        } else if (movedEarlier) {
            addHistory(order.getId(), order.getStatus(), order.getStatus(), null,
                    "Dời mốc sự cố ô về lúc báo " + formatDeadline(at) + ": phí quá giờ chỉ tính tới mốc này");
        }
        if (blocksAccess && (opened || newlyBlocked)) {
            if (!opened) {
                addHistory(order.getId(), order.getStatus(), order.getStatus(), null,
                        "KTV xác nhận ô hỏng: tạm khoá mở ô bằng mã tới khi xử lý xong");
            }
            notifyQuietly(order.getUserId(), "Ô của bạn đang được xử lý sự cố",
                    "Ô của đơn " + order.getOrderCode() + " đã được xác nhận gặp sự cố. Đồ của bạn được giữ nguyên "
                            + "trong ô, phí quá giờ tạm dừng tới khi KTV xử lý xong — bạn chưa cần thanh toán. "
                            + "Lock.R sẽ báo khi lấy được đồ.",
                    "ORDER_BOX_INCIDENT_OPENED", order.getId());
        } else if (opened) {
            notifyQuietly(order.getUserId(), "Đã ghi nhận sự cố ô",
                    "Lock.R đã nhận báo sự cố ô của đơn " + order.getOrderCode() + ". Kỹ thuật viên sẽ tới kiểm tra; "
                            + "bạn vẫn có thể mở ô bằng mã PIN để lấy đồ. Phí quá giờ tạm dừng từ lúc báo.",
                    "ORDER_BOX_INCIDENT_OPENED", order.getId());
        }
    }

    /// KTV xử lý xong sự cố ô của đơn (sửa tại chỗ, kiểm tra không lỗi, chuyển ô, hoàn tất phiếu):
    /// cộng bù thời gian bị kẹt vào hạn lấy đồ — phí quá giờ tính tiếp đúng từ mức đã dừng — và
    /// không để hạn mới sớm hơn [OrderRules#boxIncidentPickupGraceHours] giờ kể từ bây giờ.
    /// Không có sự cố đang mở thì không làm gì, nên gọi lặp (nhiều phiếu, nhiều đường xử lý) an toàn.
    @Transactional
    public OrderResponse resumeAfterBoxIncident(Long orderId, Long actorId, String note) {
        LockerOrder order = find(orderId);
        if (order.getBoxIncidentOpenedAt() == null) {
            return toResponse(order);
        }
        closeBoxIncident(order, actorId, note);
        LockerOrder saved = orderRepository.save(order);
        notifyQuietly(saved.getUserId(), "Đã xử lý xong sự cố ô",
                "Sự cố ô của đơn " + saved.getOrderCode() + " đã được xử lý. "
                        + (saved.getPickupDeadline() != null
                        ? "Bạn có thể lấy đồ tới " + formatDeadline(saved.getPickupDeadline())
                                + " — thời gian chờ KTV không bị tính phí."
                        : "Bạn có thể lấy đồ bằng mã mở tủ như bình thường."),
                "ORDER_BOX_INCIDENT_RESOLVED", saved.getId());
        publishStatusChanged(saved, saved.getStatus());
        return toResponse(saved);
    }

    /// Đóng sự cố trên đơn (chưa lưu): trả phần phí tính lố, dời hạn lấy đồ, ghi lịch sử.
    private void closeBoxIncident(LockerOrder order, Long actorId, String note) {
        LocalDateTime openedAt = order.getBoxIncidentOpenedAt();
        if (openedAt == null) {
            return;
        }
        capOvertimeAtIncident(order);
        LocalDateTime now = LocalDateTime.now();
        order.setBoxIncidentOpenedAt(null);
        order.setBoxIncidentBlocksAccess(false);
        if (order.getPickupDeadline() != null) {
            java.time.Duration stuck = java.time.Duration.between(openedAt, now);
            LocalDateTime shifted = order.getPickupDeadline().plus(stuck.isNegative() ? java.time.Duration.ZERO : stuck);
            LocalDateTime graceUntil = now.plusHours(rules.boxIncidentPickupGraceHours());
            order.setPickupDeadline(shifted.isBefore(graceUntil) ? graceUntil : shifted);
        }
        addHistory(order.getId(), order.getStatus(), order.getStatus(), actorId,
                (StringUtils.hasText(note) ? note + ". " : "")
                        + OrderDetailViews.NOTE_BOX_INCIDENT_CLOSED + ": bỏ phí quá giờ trong thời gian chờ KTV"
                        + (order.getPickupDeadline() != null
                        ? ", hạn lấy đồ mới " + formatDeadline(order.getPickupDeadline())
                        : ""));
    }

    /// Phí quá giờ đã cộng vào giá vượt mức tính tới mốc sự cố (đồng hồ chạy trước khi có cơ chế dừng,
    /// hoặc app tính lại trong lúc chờ KTV) ⇒ trả phần vượt. Chưa lưu; trả `true` khi có thay đổi.
    private boolean capOvertimeAtIncident(LockerOrder order) {
        if (order.getBoxIncidentOpenedAt() == null) {
            return false;
        }
        BigDecimal charged = order.getExtraFee() == null ? BigDecimal.ZERO : order.getExtraFee();
        BigDecimal frozen = calculatePickupOvertimeFee(order);
        if (charged.compareTo(frozen) <= 0) {
            return false;
        }
        BigDecimal excess = charged.subtract(frozen);
        order.setExtraFee(frozen);
        BigDecimal total = order.getTotalPrice() == null ? BigDecimal.ZERO : order.getTotalPrice();
        order.setTotalPrice(total.subtract(excess).max(BigDecimal.ZERO));
        if (order.getOriginalPrice() != null) {
            order.setOriginalPrice(order.getOriginalPrice().subtract(excess).max(BigDecimal.ZERO));
        }
        // Phần còn nợ chỉ là phí tính lố ⇒ đơn trở lại đã trả.
        if (!"PAID".equalsIgnoreCase(order.getPaymentStatus())
                && paidAmountOf(order).compareTo(order.getTotalPrice()) >= 0) {
            order.setPaymentStatus("PAID");
            if (order.getPaidAt() == null) {
                order.setPaidAt(LocalDateTime.now());
            }
        }
        addHistory(order.getId(), order.getStatus(), order.getStatus(), null,
                "Bỏ phí quá giờ tính sau mốc sự cố ô " + formatDeadline(order.getBoxIncidentOpenedAt())
                        + ": -" + excess.toBigInteger() + " đ");
        return true;
    }

    @Transactional
    public OrderResponse reorder(Long originalOrderId, Long userId) {
        LockerOrder original = find(originalOrderId);
        assertOwner(original, userId);
        if (!Set.of("COMPLETED", "CANCELED").contains(original.getStatus())) {
            throw new BusinessException("ORDER_STATUS_INVALID", "Only completed or canceled orders can be reordered");
        }
        String type = original.getType() == null ? "" : original.getType().toUpperCase();
        // Đặt lại đi qua đúng đường đặt mới (giữ ô + giá theo cấu hình). Loại khác không đặt lại:
        // đường tạo đơn chung tính giá theo món, đơn không có món thành 0đ và được tự ghi PAID.
        if ("SEND".equals(type)) {
            // Đơn gửi tạo trước khi bắt buộc email người nhận: không có chỗ nhập email khi đặt lại.
            if (original.getReceiverEmail() == null || original.getReceiverEmail().isBlank()) {
                throw new BusinessException("RECEIVER_EMAIL_REQUIRED",
                        "Đơn cũ chưa có email người nhận. Hãy tạo đơn gửi mới và nhập email người nhận.");
            }
            return createSend(
                    new SendOrderRequest(
                            original.getLockerId(),
                            null,
                            null,
                            original.getReceiverPhone(),
                            original.getReceiverName(),
                            original.getReceiverEmail(),
                            original.getCustomerNote(),
                            null,
                            null,
                            null,
                            original.getRentalDurationHours() == null
                                    ? null
                                    : Math.max(rules.sendPickupHours(),
                                            Math.min(rules.sendStorageMaxHours(), original.getRentalDurationHours()))),
                    userId);
        }
        if ("RENTAL".equals(type)) {
            return createRental(
                    new RentalOrderRequest(
                            original.getLockerId(),
                            null,
                            cellTypeOfRental(original),
                            resolveRentalDurationHours(original),
                            original.getCustomerNote(),
                            null,
                            null),
                    userId);
        }
        throw new BusinessException(
                "ORDER_REORDER_UNSUPPORTED", "Chỉ đặt lại được đơn gửi hàng hoặc thuê tủ");
    }

    public OrderResponse get(Long id) {
        return toResponse(find(id));
    }

    @Transactional(readOnly = true)
    public OrderSummary getSummary(Long id) {
        return toSummary(find(id));
    }

    @Transactional(readOnly = true)
    public OrderParticipantsResponse participants(Long id) {
        LockerOrder order = find(id);
        return new OrderParticipantsResponse(
                order.getId(), order.getUserId(), firstNonNull(order.getReceiverUserId(), order.getReceiverId()));
    }

    @Transactional(readOnly = true)
    public OrderStatusResponse status(Long id) {
        return status(id, null);
    }

    /// Trạng thái đơn cho người xem `viewerId`: người gửi của đơn gửi hàng đã bỏ hàng không nhận mã lấy hàng
    /// (cùng luật [OrderResponse#forViewer]).
    @Transactional(readOnly = true)
    public OrderStatusResponse status(Long id, Long viewerId) {
        return status(id, viewerId, true);
    }

    /// `nonOwnerSeesCode = false`: người xem không phải chủ đơn (người nhận đang trả phí quá hạn hỏi đơn đã PAID
    /// chưa — F2-G19) không nhận mã ở đây; người nhận xem mã ở `/api/orders/incoming/{id}`.
    @Transactional(readOnly = true)
    public OrderStatusResponse status(Long id, Long viewerId, boolean nonOwnerSeesCode) {
        LockerOrder order = find(id);
        boolean owner = viewerId != null && viewerId.equals(order.getUserId());
        boolean hideCode = ("SEND".equalsIgnoreCase(order.getType()) && "STORING".equalsIgnoreCase(order.getStatus())
                && owner)
                || (!nonOwnerSeesCode && viewerId != null && !owner);
        return new OrderStatusResponse(
                order.getId(),
                order.getStatus(),
                statusDescription(order.getStatus()),
                hideCode ? null : order.getPinCode(),
                order.getLockerId(),
                order.getReceiveBoxId() == null ? order.getSendBoxId() : order.getReceiveBoxId(),
                order.getIntendedReceiveAt(),
                isPaidOrFree(order),
                nextAction(order),
                order.getPaymentStatus(),
                order.getPaidAmount(),
                amountDue(order));
    }

    /// Còn phải trả = tổng đơn − đã nhận (không âm); đơn đã PAID thì 0.
    private static BigDecimal amountDue(LockerOrder order) {
        if (isPaidOrFree(order)) {
            return BigDecimal.ZERO;
        }
        BigDecimal paid = order.getPaidAmount() == null ? BigDecimal.ZERO : order.getPaidAmount();
        return order.getTotalPrice().subtract(paid).max(BigDecimal.ZERO);
    }

    private static boolean isPaidOrFree(LockerOrder order) {
        BigDecimal total = order.getTotalPrice();
        return "PAID".equalsIgnoreCase(order.getPaymentStatus())
                || total == null
                || total.compareTo(BigDecimal.ZERO) <= 0;
    }

    @Transactional(readOnly = true)
    OrderResponse getByPin(String pinCode) {
        Optional<LockerOrder> orderOpt = orderRepository.findByPinCode(pinCode);
        if (orderOpt.isPresent()) {
            LockerOrder order = orderOpt.get();
            assertAccessCredentialActive(order);
            assertCodeLookupAllowed(order);
            return kioskAccessResponse(order);
        }
        if (droneParcelIncidentRepository != null) {
            Optional<DroneParcelIncident> incidentOpt =
                    droneParcelIncidentRepository.findFirstByRecoveryBoxPinAndRecoveryBoxIdIsNotNull(pinCode);
            if (incidentOpt.isPresent()) {
                return incidentCustodyResponse(incidentOpt.get());
            }
        }
        throw new BusinessException("ORDER_NOT_FOUND", "Order not found for PIN");
    }

    // Single entry point for the cabinet screen: a 6-digit PIN or a signed QR
    // token are interchangeable access credentials.
    public OrderResponse getByAccess(String code) {
        if (!StringUtils.hasText(code)) {
            throw new BusinessException("INVALID_ACCESS_CODE", "Access code is required");
        }
        String trimmed = code.trim();
        if (trimmed.startsWith(QrTokenService.PREFIX)) {
            Long orderId = qrTokenService.parseOrderId(trimmed);
            if (orderId == null) {
                throw new BusinessException("INVALID_ACCESS_CODE", "Malformed QR token");
            }
            LockerOrder order = find(orderId);
            if (!qrTokenService.matches(trimmed, order.getId(), order.getPinCode())) {
                throw new BusinessException("INVALID_ACCESS_CODE", "QR token expired or revoked");
            }
            assertAccessCredentialActive(order);
            assertCodeLookupAllowed(order);
            return toResponse(order);
        }
        return getByPin(trimmed);
    }

    @Transactional
    public int sendPickupReminders() {
        LocalDateTime now = LocalDateTime.now();
        int sent = 0;
        List<LockerOrder> candidates = new java.util.ArrayList<>();
        candidates.addAll(orderRepository.findByStatusOrderByCreatedAtDesc("RETURNED"));
        candidates.addAll(orderRepository.findByStatusOrderByCreatedAtDesc("STORING"));
        for (LockerOrder order : candidates) {
            if (OrderAccessPolicy.hasOpenBoxIncident(order)) {
                // Khách không lấy được đồ vì ô hỏng: không nhắc "phí đang tính"; trả phí tính lố nếu có.
                if (capOvertimeAtIncident(order)) {
                    orderRepository.save(order);
                }
                continue;
            }
            if (order.getPickupDeadline() == null || now.isBefore(order.getPickupDeadline())) {
                continue;
            }
            if (order.getLastReminderAt() != null
                    && order.getLastReminderAt().isAfter(now.minusMinutes(rules.reminderCooldownMinutes()))) {
                continue;
            }
            boolean rental = "RENTAL".equalsIgnoreCase(order.getType());
            String deadline = formatDeadline(order.getPickupDeadline());
            notifyQuietly(order.getUserId(),
                    rental ? "Đã hết giờ thuê ô" : "Đơn hàng quá hạn lấy",
                    (rental
                            ? "Đơn thuê " + order.getOrderCode() + " đã hết giờ lúc " + deadline
                                    + ". Vui lòng lấy đồ hoặc gia hạn; phí quá giờ đang được tính."
                            : "Đơn " + order.getOrderCode() + " đã quá hạn lấy hàng (" + deadline
                                    + "). Người nhận lấy càng sớm càng tốt; phí quá giờ đang được tính."),
                    "ORDER_PICKUP_OVERDUE", order.getId());
            if (order.getReceiverId() != null) {
                notifyQuietly(order.getReceiverId(), "Kiện hàng đang chờ bạn quá hạn",
                        "Kiện hàng của đơn " + order.getOrderCode() + " vẫn đang chờ trong tủ, đã quá hạn lấy "
                                + deadline + ". Phí quá giờ đang được tính.",
                        "ORDER_PICKUP_OVERDUE", order.getId());
            }
            order.setLastReminderAt(now);
            orderRepository.save(order);
            sent++;
        }
        if (sent > 0) {
            log.info("Pickup reminders sent: {}", sent);
        }
        return sent;
    }

    /// Không bọc cả hàm trong một giao dịch (F3-G33): dựng danh sách gọi locker/user/payment-service, giữ kết nối
    /// CSDL suốt lúc chờ làm cạn pool và treo cả order lẫn locker-service. Chỉ phần tự huỷ đơn chưa thanh toán
    /// quá hạn (hiếm) chạy trong giao dịch riêng, ngắn.
    public List<OrderResponse> listByUser(Long userId) {
        int autoCancelUnpaidMinutes = rules.autoCancelUnpaidMinutes();
        LocalDateTime cutoffUnpaid = LocalDateTime.now().minusMinutes(autoCancelUnpaidMinutes);
        List<LockerOrder> orders = orderRepository.findByUserIdOrderByCreatedAtDesc(userId);
        List<LockerOrder> staleUnpaid = orders.stream()
                .filter(order -> staleUnpaid(order, cutoffUnpaid))
                .toList();
        if (!staleUnpaid.isEmpty()) {
            inTransaction(() -> {
                for (LockerOrder loaded : staleUnpaid) {
                    // Đọc lại trong giao dịch: khách có thể vừa thanh toán xong giữa hai lần đọc.
                    LockerOrder order = orderRepository.findById(loaded.getId()).orElse(loaded);
                    if (!staleUnpaid(order, cutoffUnpaid)) {
                        continue;
                    }
                    order.setPinCode(null);
                    releaseBoxes(order);
                    transition(
                            order,
                            "CANCELED",
                            null,
                            null,
                            "Tự hủy: chưa thanh toán trong " + autoCancelUnpaidMinutes + " phút; đã nhả ô");
                }
            });
            orders = orderRepository.findByUserIdOrderByCreatedAtDesc(userId);
        }
        // Lịch sử của cả danh sách trong một truy vấn (mốc thời gian của từng đơn).
        Map<Long, List<OrderStatusHistory>> histories = new HashMap<>();
        if (!orders.isEmpty()) {
            historyRepository.findByOrderIdInOrderByCreatedAtAscIdAsc(
                            orders.stream().map(LockerOrder::getId).toList())
                    .forEach(h -> histories.computeIfAbsent(h.getOrderId(), k -> new ArrayList<>()).add(h));
        }
        return orders.stream()
                .map(order -> toResponse(order, histories.getOrDefault(order.getId(), List.of())))
                .toList();
    }

    public List<OrderResponse> list(String status, String type, Long staffId) {
        if (staffId != null) {
            return orderRepository.findByStaffIdOrderByCreatedAtDesc(staffId).stream().map(this::toResponse).toList();
        }
        return orderRepository.findAll().stream()
                .filter(o -> !StringUtils.hasText(status) || status.equalsIgnoreCase(o.getStatus()))
                .filter(o -> !StringUtils.hasText(type) || type.equalsIgnoreCase(o.getType()))
                .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public Map<String, Object> statistics() {
        Map<String, Object> result = new HashMap<>();
        List<LockerOrder> orders = orderRepository.findAll();
        var startOfToday = LocalDate.now().atStartOfDay();

        result.put("totalOrders", orders.size());
        result.put(
                "byStatus",
                orders.stream()
                        .collect(
                                java.util.stream.Collectors.groupingBy(
                                        LockerOrder::getStatus, java.util.stream.Collectors.counting())));

        // Order-owned dashboard metrics (computed from this service's data only).
        long ordersToday =
                orders.stream()
                        .filter(o -> o.getCreatedAt() != null && !o.getCreatedAt().isBefore(startOfToday))
                        .count();
        result.put("ordersToday", ordersToday);

        long pendingOrders =
                orders.stream()
                        .filter(
                                o -> {
                                    String s = o.getStatus() == null ? "" : o.getStatus().toUpperCase();
                                    return !s.equals("COMPLETED") && !s.equals("CANCELED") && !s.equals("CANCELLED");
                                })
                        .count();
        result.put("pendingOrders", pendingOrders);

        BigDecimal totalRevenue =
                orders.stream()
                        .filter(o -> "COMPLETED".equalsIgnoreCase(o.getStatus()))
                        .map(o -> o.getTotalPrice() == null ? BigDecimal.ZERO : o.getTotalPrice())
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        result.put("totalRevenue", totalRevenue);

        BigDecimal revenueToday =
                orders.stream()
                        .filter(o -> "COMPLETED".equalsIgnoreCase(o.getStatus()))
                        .filter(
                                o -> {
                                    var when = o.getCompletedAt() != null ? o.getCompletedAt() : o.getCreatedAt();
                                    return when != null && !when.isBefore(startOfToday);
                                })
                        .map(o -> o.getTotalPrice() == null ? BigDecimal.ZERO : o.getTotalPrice())
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        result.put("revenueToday", revenueToday);

        return result;
    }

    @Transactional(readOnly = true)
    public Map<String, Object> revenue() {
        BigDecimal total =
                orderRepository.findAll().stream()
                        .filter(order -> "COMPLETED".equalsIgnoreCase(order.getStatus()))
                        .map(LockerOrder::getTotalPrice)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        return Map.of("totalRevenue", total);
    }

    @Transactional
    public OrderRatingResponse rate(Long orderId, OrderRatingRequest request, Long userId) {
        LockerOrder order = find(orderId);
        assertOwner(order, userId);
        validateStatus(order, Set.of("COMPLETED"));
        OrderRating rating = ratingRepository.findByOrderId(orderId).orElseGet(OrderRating::new);
        rating.setOrderId(orderId);
        rating.setUserId(userId);
        rating.setRating(request.rating());
        rating.setComment(request.comment());
        return toRating(ratingRepository.save(rating));
    }

    @Transactional(readOnly = true)
    public List<OrderRatingResponse> myRatings(Long userId) {
        return ratingRepository.findByUserIdOrderByCreatedAtDesc(userId).stream().map(this::toRating).toList();
    }

    @Transactional(readOnly = true)
    public OrderRatingResponse rating(Long orderId) {
        return ratingRepository.findByOrderId(orderId).map(this::toRating).orElseThrow(() -> new NotFoundException("OrderRating", orderId));
    }

    @Transactional
    public OrderComplaintResponse complain(Long orderId, OrderComplaintRequest request, Long userId) {
        LockerOrder order = find(orderId);
        assertOwner(order, userId);
        OrderComplaint complaint = new OrderComplaint();
        complaint.setOrderId(orderId);
        complaint.setUserId(userId);
        complaint.setType(StringUtils.hasText(request.type()) ? request.type().toUpperCase() : "OTHER");
        complaint.setDescription(request.description());
        return toComplaint(complaintRepository.save(complaint));
    }

    @Transactional(readOnly = true)
    public List<OrderComplaintResponse> complaints(Long orderId) {
        return complaintRepository.findByOrderIdOrderByCreatedAtDesc(orderId).stream().map(this::toComplaint).toList();
    }

    @Transactional(readOnly = true)
    public List<OrderComplaintResponse> myComplaints(Long userId) {
        return complaintRepository.findByUserIdOrderByCreatedAtDesc(userId).stream().map(this::toComplaint).toList();
    }

    @Transactional(readOnly = true)
    public List<OrderTimelineEvent> timeline(Long orderId) {
        return historyRepository.findByOrderIdOrderByCreatedAtAsc(orderId).stream()
                .map(h -> new OrderTimelineEvent(h.getOldStatus(), h.getNewStatus(), h.getChangedByUserId(), h.getNote(),
                        h.getCreatedAt(), h.getLatitude(), h.getLongitude(), h.getLocationSource()))
                .toList();
    }

    /// `lockerId` null (hoặc ≤ 0) = toàn hệ thống; có tủ thì tủ phải tồn tại.
    @Transactional
    public PromotionView createPromotion(PromotionRequest request, Long createdByUserId) {
        Long lockerId = normalizeLockerId(request.lockerId());
        promotionViews.assertLockerExists(lockerId);
        Promotion promotion = new Promotion();
        promotion.setCode(request.code().toUpperCase());
        promotion.setName(request.name());
        promotion.setDiscountType(StringUtils.hasText(request.discountType()) ? request.discountType().toUpperCase() : "FIXED_AMOUNT");
        promotion.setDiscountValue(request.discountValue() == null ? BigDecimal.ZERO : request.discountValue());
        promotion.setMaxDiscountAmount(request.maxDiscountAmount());
        promotion.setMinOrderAmount(request.minOrderAmount());
        promotion.setStackable(Boolean.TRUE.equals(request.stackable()));
        promotion.setStatus(StringUtils.hasText(request.status()) ? request.status().toUpperCase() : "ACTIVE");
        promotion.setStartAt(request.startAt());
        promotion.setEndAt(request.endAt());
        promotion.setLockerId(lockerId);
        promotion.setTotalUsageLimit(request.totalUsageLimit());
        promotion.setPerUserLimit(request.perUserLimit());
        promotion.setDescription(request.description());
        promotion.setPointsCost(request.pointsCost() == null || request.pointsCost() <= 0 ? null : request.pointsCost());
        promotion.setCreatedByUserId(createdByUserId);
        Promotion saved = promotionRepository.save(promotion);
        CatalogChangeEvents.publish(rabbitTemplate, "order-service", CatalogChangeEvents.PROMOTION, saved.getId());
        return promotionViews.view(saved, true);
    }

    /// Danh sách admin. `lockerId` > 0 ⇒ chỉ mã của tủ đó; `lockerId` = 0 hoặc `scope=GLOBAL` ⇒ chỉ mã toàn
    /// hệ thống; `scope=LOCKER` ⇒ mọi mã theo tủ.
    public List<PromotionView> promotions(String code, String status, Long lockerId, String scope) {
        String q = code == null ? null : code.toLowerCase();
        boolean globalOnly = (lockerId != null && lockerId <= 0) || "GLOBAL".equalsIgnoreCase(scope);
        boolean lockerOnly = "LOCKER".equalsIgnoreCase(scope);
        return promotionViews.views(promotionRepository.findAll().stream()
                .filter(p -> !StringUtils.hasText(status) || status.equalsIgnoreCase(p.getStatus()))
                .filter(p -> q == null || p.getCode().toLowerCase().contains(q)
                        || (p.getName() != null && p.getName().toLowerCase().contains(q)))
                .filter(p -> !globalOnly || p.getLockerId() == null)
                .filter(p -> !lockerOnly || p.getLockerId() != null)
                .filter(p -> globalOnly || lockerId == null || lockerId <= 0 || lockerId.equals(p.getLockerId()))
                .toList(), true);
    }

    @Transactional(readOnly = true)
    public Promotion promotion(Long id) {
        return promotionRepository.findById(id).orElseThrow(() -> new NotFoundException("Promotion", id));
    }

    public PromotionView promotionView(Long id) {
        return promotionViews.view(promotion(id), true);
    }

    /// Bản admin của một mã vừa đổi ở nơi khác (ảnh khuyến mãi).
    public PromotionView adminView(Promotion promotion) {
        return promotionViews.view(promotion, true);
    }

    /// Ghi đúng giá trị client gửi, kể cả `lockerId` null (= chuyển về toàn hệ thống). Khoá hàng mã để không
    /// ghi đè lượt dùng vừa được cộng bởi đơn đang tạo.
    @Transactional
    public PromotionView updatePromotion(Long id, PromotionRequest request) {
        Promotion promotion = promotionRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new NotFoundException("Promotion", id));
        Long lockerId = normalizeLockerId(request.lockerId());
        if (lockerId != null && !lockerId.equals(promotion.getLockerId())) {
            promotionViews.assertLockerExists(lockerId);
        }
        promotion.setCode(request.code().toUpperCase());
        promotion.setName(request.name());
        promotion.setDiscountType(StringUtils.hasText(request.discountType()) ? request.discountType().toUpperCase() : promotion.getDiscountType());
        promotion.setDiscountValue(request.discountValue() == null ? BigDecimal.ZERO : request.discountValue());
        promotion.setMaxDiscountAmount(request.maxDiscountAmount());
        promotion.setMinOrderAmount(request.minOrderAmount());
        promotion.setStackable(Boolean.TRUE.equals(request.stackable()));
        promotion.setStatus(StringUtils.hasText(request.status()) ? request.status().toUpperCase() : promotion.getStatus());
        promotion.setStartAt(request.startAt());
        promotion.setEndAt(request.endAt());
        promotion.setLockerId(lockerId);
        promotion.setTotalUsageLimit(request.totalUsageLimit());
        promotion.setPerUserLimit(request.perUserLimit());
        promotion.setDescription(request.description());
        promotion.setPointsCost(request.pointsCost() == null || request.pointsCost() <= 0 ? null : request.pointsCost());
        Promotion saved = promotionRepository.save(promotion);
        CatalogChangeEvents.publish(rabbitTemplate, "order-service", CatalogChangeEvents.PROMOTION, saved.getId());
        return promotionViews.view(saved, true);
    }

    private static Long normalizeLockerId(Long lockerId) {
        return lockerId == null || lockerId <= 0 ? null : lockerId;
    }

    /// Xóa một mã đã có lượt dùng/đã được khách lưu lại sẽ mất dữ liệu lịch
    /// sử (audit khuyến mãi, số tiền đã giảm cho từng đơn). Chặn và yêu cầu
    /// chuyển INACTIVE thay vì xóa. Mã chưa dùng thì xoá mềm: biến khỏi mọi truy vấn (@SQLRestriction)
    /// nhưng còn trong DB kèm lý do.
    @Transactional
    public void deletePromotion(Long id, String reason, Long actorUserId) {
        String deleteReason = DeleteReason.require(reason);
        Promotion promotion = promotion(id);
        if (promotionUsageRepository.existsByPromotionId(id)
                || promotionClaimRepository.existsByPromotionId(id)) {
            throw new BusinessException(
                    "PROMOTION_HAS_HISTORY",
                    "Mã đã có lượt sử dụng hoặc đã có khách lưu lại — hãy chuyển sang Ngừng hoạt động thay vì xoá");
        }
        promotion.setDeletedAt(LocalDateTime.now());
        promotion.setDeletedBy(actorUserId);
        promotion.setDeletedReason(deleteReason);
        promotionRepository.save(promotion);
        CatalogChangeEvents.publish(rabbitTemplate, "order-service", CatalogChangeEvents.PROMOTION, id);
    }

    public List<PromotionView> promotionsByStatus(String status) {
        return promotionViews.views(promotionRepository.findByStatus(status.toUpperCase()), true);
    }

    public List<PromotionView> searchPromotions(String keyword) {
        String lower = keyword == null ? "" : keyword.toLowerCase();
        return promotionViews.views(promotionRepository.findAll().stream()
                .filter(p -> p.getCode().toLowerCase().contains(lower)
                        || (p.getName() != null && p.getName().toLowerCase().contains(lower)))
                .toList(), true);
    }

    /// Admin tra mã: chỉ kiểm hiệu lực/lượt, không kiểm tủ.
    public Map<String, Object> validatePromotion(String code) {
        return validatePromotion(code, null, null, null, false);
    }

    public Map<String, Object> validatePromotion(String code, Long lockerId, Long userId) {
        return validatePromotion(code, lockerId, userId, null, true);
    }

    /// Validate mã cho client: hiệu lực, tủ áp dụng (mã theo tủ mà `lockerId` thiếu hoặc khác ⇒
    /// `valid:false`, lý do nêu tên tủ), đơn tối thiểu khi có `orderTotal`, lượt dùng còn lại của `userId`.
    /// Trả `{code, valid, reason?, promotion}` — promotion là DTO đã lọc (không lộ createdByUserId…).
    public Map<String, Object> validatePromotion(
            String code, Long lockerId, Long userId, BigDecimal orderTotal, boolean checkLocker) {
        Promotion promotion = promotionRepository.findByCodeIgnoreCase(code).orElse(null);
        String reason = checkLocker && rules.maxVouchersPerOrder() <= 0
                ? "hệ thống đang tạm ngưng áp dụng mã giảm giá"
                : benefits.ineligibleReason(promotion, lockerId, userId, orderTotal, checkLocker);
        Map<String, Object> result = new HashMap<>();
        result.put("code", code);
        result.put("valid", reason == null);
        if (reason != null) {
            result.put("reason", "Mã " + code.toUpperCase() + ": " + reason);
        }
        result.put("promotion", promotion == null ? null : promotionSummary(promotion,
                promotionViews.lockers(java.util.Collections.singletonList(promotion.getLockerId()))));
        return result;
    }

    /// Các field promotion an toàn để trả cho client (mobile PromoCodeField đọc
    /// discountType/discountValue/maxDiscountAmount/minOrderAmount) + tủ áp dụng (null = toàn hệ thống).
    private Map<String, Object> promotionSummary(Promotion promotion, Map<Long, LockerInfo> lockers) {
        LockerInfo locker = promotion.getLockerId() == null ? null : lockers.get(promotion.getLockerId());
        Map<String, Object> summary = new HashMap<>();
        summary.put("id", promotion.getId());
        summary.put("code", promotion.getCode());
        summary.put("name", promotion.getName());
        summary.put("description", promotion.getDescription());
        summary.put("imageUrl", promotion.getImageUrl());
        summary.put("discountType", promotion.getDiscountType());
        summary.put("discountValue", promotion.getDiscountValue());
        summary.put("maxDiscountAmount", promotion.getMaxDiscountAmount());
        summary.put("minOrderAmount", promotion.getMinOrderAmount());
        summary.put("stackable", promotion.getStackable());
        summary.put("status", promotion.getStatus());
        summary.put("startAt", promotion.getStartAt());
        summary.put("endAt", promotion.getEndAt());
        summary.put("lockerId", promotion.getLockerId());
        summary.put("lockerCode", locker == null ? null : locker.code());
        summary.put("lockerName", locker == null ? null : locker.name());
        summary.put("totalUsageLimit", promotion.getTotalUsageLimit());
        summary.put("perUserLimit", promotion.getPerUserLimit());
        summary.put("usageCount", promotion.getUsageCount());
        summary.put("pointsCost", promotion.getPointsCost());
        return summary;
    }

    /// User lưu một mã vào "ví voucher". Idempotent: đã lưu rồi thì trả claim cũ.
    @Transactional
    public Map<String, Object> claimPromotion(Long promotionId, Long userId) {
        Promotion promotion = promotion(promotionId);
        if (!promotion.activeNow()) {
            throw new BusinessException("PROMOTION_INVALID", "Khuyến mãi không còn hiệu lực");
        }
        if (promotion.exchangeable()) {
            throw new BusinessException("PROMOTION_EXCHANGE_REQUIRED",
                    "Voucher này đổi bằng " + OrderBenefitService.points(promotion.getPointsCost())
                            + " — hãy đổi ở mục Đổi điểm");
        }
        PromotionClaim claim =
                promotionClaimRepository
                        .findByPromotionIdAndUserId(promotionId, userId)
                        .orElseGet(() -> {
                            PromotionClaim created = new PromotionClaim();
                            created.setPromotionId(promotionId);
                            created.setUserId(userId);
                            return promotionClaimRepository.save(created);
                        });
        return voucherView(claim, promotion,
                promotionViews.lockers(java.util.Collections.singletonList(promotion.getLockerId())));
    }

    /// "Ví voucher" của user: các mã đã lưu kèm trạng thái SAVED/USED/EXPIRED. Có `lockerId` ⇒ chỉ mã toàn
    /// hệ thống + mã của đúng tủ đó.
    public List<Map<String, Object>> myVouchers(Long userId, String status, Long lockerId) {
        List<PromotionClaim> claims = promotionClaimRepository.findByUserIdOrderByCreatedAtDesc(userId);
        Map<Long, Promotion> promotions = new HashMap<>();
        promotionRepository.findAllById(claims.stream().map(PromotionClaim::getPromotionId).distinct().toList())
                .forEach(p -> promotions.put(p.getId(), p));
        List<Promotion> visible = promotions.values().stream()
                .filter(p -> availableAt(p, lockerId))
                .toList();
        Map<Long, LockerInfo> lockers = promotionViews.lockers(visible.stream().map(Promotion::getLockerId).toList());
        return claims.stream()
                .map(claim -> {
                    Promotion promotion = promotions.get(claim.getPromotionId());
                    return promotion == null || !availableAt(promotion, lockerId)
                            ? null : voucherView(claim, promotion, lockers);
                })
                .filter(java.util.Objects::nonNull)
                .filter(v -> !StringUtils.hasText(status) || status.equalsIgnoreCase((String) v.get("status")))
                .toList();
    }

    public List<Map<String, Object>> myVouchers(Long userId, String status) {
        return myVouchers(userId, status, null);
    }

    /// `lockerId` null ⇒ mọi mã; có ⇒ mã toàn hệ thống hoặc mã của đúng tủ đó.
    private static boolean availableAt(Promotion promotion, Long lockerId) {
        return lockerId == null || promotion.getLockerId() == null || promotion.getLockerId().equals(lockerId);
    }

    private Map<String, Object> voucherView(PromotionClaim claim, Promotion promotion, Map<Long, LockerInfo> lockers) {
        // SAVED nhưng khuyến mãi đã hết hiệu lực -> hiển thị EXPIRED.
        String status = claim.getStatus();
        if ("SAVED".equals(status) && !promotion.activeNow()) {
            status = "EXPIRED";
        }
        Map<String, Object> view = new HashMap<>(promotionSummary(promotion, lockers));
        view.put("id", claim.getId());
        view.put("promotionId", promotion.getId());
        view.put("status", status);
        view.put("savedAt", claim.getCreatedAt());
        view.put("usedAt", claim.getUsedAt());
        return view;
    }

    /// Mã đang chạy cho app. Có `lockerId` ⇒ mã toàn hệ thống + mã của đúng tủ đó; không có ⇒ tất cả.
    public List<PromotionView> activePromotions(Long lockerId) {
        return promotionViews.views(promotionRepository.findByStatus("ACTIVE").stream()
                .filter(Promotion::activeNow)
                // Voucher đổi bằng điểm có danh sách riêng (/api/promotions/exchangeable).
                .filter(p -> !p.exchangeable())
                .filter(p -> availableAt(p, lockerId))
                .toList(), false);
    }

    public List<PromotionView> activePromotions() {
        return activePromotions(null);
    }

    // Reservation TTL: an unconfirmed (INITIALIZED) order keeps its send cell in
    // RESERVED. If the customer never drops their items within the hold window,
    // sweep the order to CANCELED *and release the cell* — otherwise the cell
    // stays stuck RESERVED forever (the old version only flipped the status).
    @Transactional
    public Map<String, Object> autoCancelUnconfirmedOrders() {
        int autoCancelHours = rules.autoCancelHours();
        int autoCancelUnpaidMinutes = rules.autoCancelUnpaidMinutes();
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime cutoffPaid = now.minusHours(autoCancelHours);
        LocalDateTime cutoffUnpaid = now.minusMinutes(autoCancelUnpaidMinutes);
        int canceled = 0;
        // Đơn đã trả tiền bị tự huỷ: nơi gọi tạo yêu cầu hoàn tiền SAU khi giao dịch này commit.
        List<Long> paidCanceled = new ArrayList<>();
        for (LockerOrder order : orderRepository.findByStatusOrderByCreatedAtDesc("INITIALIZED")) {
            if (order.getCreatedAt() == null) {
                continue;
            }
            boolean paid = isOrderPaid(order);
            LocalDateTime cutoff = paid ? cutoffPaid : cutoffUnpaid;
            if (order.getCreatedAt().isAfter(cutoff)) {
                continue;
            }
            order.setPinCode(null);
            releaseBoxes(order);
            String reason = paid
                    ? "Tự hủy: không xác nhận bỏ đồ trong " + autoCancelHours + " giờ; đã nhả ô"
                    : "Tự hủy: chưa thanh toán trong " + autoCancelUnpaidMinutes + " phút; đã nhả ô";
            transition(
                    order,
                    "CANCELED",
                    null,
                    null,
                    reason);
            if (paid) {
                paidCanceled.add(order.getId());
            }
            canceled++;
        }
        if (canceled > 0) {
            log.info("Auto-canceled unconfirmed orders and released their cells: {}", canceled);
        }
        return Map.of("canceledOrders", canceled, "paidCanceledOrderIds", paidCanceled);
    }

    @Transactional
    public Map<String, Object> releaseBoxesAfterCompletion() {
        Set<Long> heldBoxIds = collectHeldBoxIds();
        Set<Long> releasedBoxIds = new LinkedHashSet<>();
        int skipped = 0;
        for (LockerOrder order : orderRepository.findByStatusOrderByCreatedAtDesc("COMPLETED")) {
            for (Long boxId : allBoxIdsOf(order)) {
                if (boxId == null) {
                    continue;
                }
                if (heldBoxIds.contains(boxId)) {
                    skipped++;
                    continue;
                }
                if (releasedBoxIds.add(boxId)) {
                    lockerClient.releaseBox(boxId);
                }
            }
        }
        return Map.of("status", "completed", "releasedBoxes", releasedBoxIds.size(), "skippedHeldBoxes", skipped);
    }

    private Set<Long> collectHeldBoxIds() {
        List<LockerOrder> activeOrders = new ArrayList<>();
        for (String status : List.of("INITIALIZED", "AWAITING_DISPATCH", "STORING", "RETURNED")) {
            activeOrders.addAll(orderRepository.findByStatusOrderByCreatedAtDesc(status));
        }
        Set<Long> heldBoxIds = new java.util.HashSet<>();
        for (LockerOrder order : activeOrders) {
            heldBoxIds.addAll(allBoxIdsOf(order));
        }
        for (LockerOrder order : orderRepository.findByStatusAndStorageStageOrderByCreatedAtDesc(
                "EXPIRED", STORAGE_AWAITING_RETRIEVAL)) {
            if (order.getStorageRetrievalBoxId() != null) {
                heldBoxIds.add(order.getStorageRetrievalBoxId());
            } else {
                Long boxId = activeBoxId(order);
                if (boxId != null) {
                    heldBoxIds.add(boxId);
                }
            }
        }
        for (LockerOrder order : orderRepository
                .findByTypeAndStatusAndParcelDroppedAtIsNotNullAndParcelReturnedAtIsNull("DRONE_DELIVERY", "CANCELED")) {
            if (order.getSourceBoxId() != null) {
                heldBoxIds.add(order.getSourceBoxId());
            }
        }
        if (droneParcelIncidentRepository != null) {
            for (DroneParcelIncident incident : droneParcelIncidentRepository.findByRecoveryBoxIdIsNotNull()) {
                if (incident.getRecoveryBoxId() != null) {
                    heldBoxIds.add(incident.getRecoveryBoxId());
                }
            }
        }
        return heldBoxIds;
    }

    private static List<Long> allBoxIdsOf(LockerOrder order) {
        List<Long> ids = new ArrayList<>(4);
        if (order.getSendBoxId() != null) {
            ids.add(order.getSendBoxId());
        }
        if (order.getReceiveBoxId() != null) {
            ids.add(order.getReceiveBoxId());
        }
        if (order.getReservedBoxId() != null) {
            ids.add(order.getReservedBoxId());
        }
        if (order.getSourceBoxId() != null) {
            ids.add(order.getSourceBoxId());
        }
        return ids;
    }

    // G3: nhắc + tính phí quá hạn là chưa đủ — ô bị chiếm vô thời hạn tới khi có
    // lệnh complete. Sau `overdue-release-hours` giờ kể từ pickupDeadline, chốt
    // phí quá hạn, chuyển đơn sang EXPIRED (đồ dời vào kho, nhận lại qua nhân
    // viên bằng checkout) và nhả ô. PIN bị thu hồi vì ô có thể cấp cho đơn khác.
    @Transactional
    public Map<String, Object> releaseOverdueOrders() {
        int overdueReleaseHours = rules.overdueReleaseHours();
        if (overdueReleaseHours <= 0) {
            return Map.of("expiredOrders", 0);
        }
        LocalDateTime cutoff = LocalDateTime.now().minusHours(overdueReleaseHours);
        int expired = 0;
        List<LockerOrder> candidates = new ArrayList<>();
        candidates.addAll(orderRepository.findByStatusOrderByCreatedAtDesc("STORING"));
        candidates.addAll(orderRepository.findByStatusOrderByCreatedAtDesc("RETURNED"));
        for (LockerOrder order : candidates) {
            if (order.getPickupDeadline() == null || order.getPickupDeadline().isAfter(cutoff)) {
                continue;
            }
            if (OrderAccessPolicy.hasOpenBoxIncident(order)) {
                // Đồ kẹt trong ô hỏng: không dời về kho / tính phí tới khi KTV xử lý.
                continue;
            }
            boolean isRental = "RENTAL".equalsIgnoreCase(order.getType())
                    || "RENTAL".equalsIgnoreCase(order.getServiceCategory());
            if (isRental && !rules.rentalAutoReleaseEnabled()) {
                // Đơn thuê tủ không tự động dời về kho theo cấu hình admin — tiếp tục giữ tại tủ
                continue;
            }
            startStorageRetrieval(order, null,
                    "Quá hạn lấy hàng quá " + overdueReleaseHours
                            + " giờ: khoá lấy hàng tại tủ, giao KTV phụ trách tủ mang đồ về quầy");
            expired++;
        }
        // Lần trước chưa giao được phiếu cho KTV (locker-service lỗi) ⇒ thử lại.
        int retried = 0;
        for (LockerOrder order : orderRepository.findByStatusAndStorageStageOrderByCreatedAtDesc(
                "EXPIRED", STORAGE_AWAITING_RETRIEVAL)) {
            if (order.getStorageRetrievalTicketId() == null && requestStorageRetrievalTask(order)) {
                retried++;
            }
        }
        if (expired > 0) {
            log.info("Overdue orders moved to storage (EXPIRED), retrieval tasks given to locker technicians: {}", expired);
        }
        return Map.of("expiredOrders", expired, "retrievalTasksRetried", retried);
    }

    static final String STORAGE_AWAITING_RETRIEVAL = "AWAITING_RETRIEVAL";
    static final String STORAGE_IN_TRANSIT = "IN_TRANSIT";
    static final String STORAGE_DELIVERED = "DELIVERED";
    static final String STORAGE_IN_STORAGE = "IN_STORAGE";

    /// Đơn quá hạn quá lâu ⇒ EXPIRED, giai đoạn "Chờ mang về kho": chốt phí quá hạn, huỷ PIN (khách không lấy tại
    /// tủ được nữa) nhưng GIỮ ô — đồ còn bên trong — và giao phiếu cho KTV phụ trách tủ lấy đồ ra, mang về quầy.
    /// Ô chỉ nhả khi KTV xác nhận đã lấy đồ ra ([#markStorageRetrieved]). Dùng chung cho job quá hạn và admin đổi tay.
    private OrderResponse startStorageRetrieval(LockerOrder order, Long actorId, String note) {
        freezeOvertimeFee(order);
        Long boxId = activeBoxId(order);
        // Mã khách cũ hết hiệu lực; mã mới là OTP mở ô của KTV (chỉ hiện trong phiếu, khách không thấy).
        order.setPinCode(boxId == null ? null : generatePinCode());
        order.setPinCodeIssuedAt(boxId == null ? null : LocalDateTime.now());
        order.setStorageCodeExpiresAt(boxId == null ? null : LocalDateTime.now().plusHours(12));
        order.setStorageRetrievalBoxId(boxId);
        // Đồ không nằm trong ô nào (vd. đã niêm phong về Hub) ⇒ không cần KTV lấy, chờ quầy nhận.
        order.setStorageStage(boxId == null ? STORAGE_IN_TRANSIT : STORAGE_AWAITING_RETRIEVAL);
        OrderResponse response = transition(order, "EXPIRED", actorId, null, note);
        if (boxId != null) {
            requestStorageRetrievalTask(order);
        }
        notifyStorageStarted(order);
        return response;
    }

    /// Chuyển kiện của sự cố rơi kiện sang quy trình lưu kho & trao trả trực tiếp tại quầy (`EXPIRED`):
    /// miễn phí lưu giữ (0đ PAID); nếu kiện vẫn đang giữ trong ô tủ tại trạm thu hồi thì lập phiếu cho KTV
    /// mang về quầy (`AWAITING_RETRIEVAL`), còn nếu đã ra ngoài ô tủ thì vào thẳng `IN_STORAGE` để trao trả.
    @Transactional
    public OrderResponse transferIncidentParcelToStorage(
            LockerOrder order, Long recoveryLockerId, Long recoveryBoxId, Long actorId, String note) {
        if (recoveryBoxId != null && recoveryLockerId != null) {
            order.setLockerId(recoveryLockerId);
        }
        order.setSendBoxId(recoveryBoxId);
        order.setReceiveBoxId(null);
        order.setSourceBoxId(null);
        order.setExtraFee(BigDecimal.ZERO);
        order.setDiscount(BigDecimal.ZERO);
        order.setTotalPrice(BigDecimal.ZERO);
        order.setPaymentStatus("PAID");
        if (order.getPaidAt() == null) {
            order.setPaidAt(LocalDateTime.now());
        }
        if (recoveryBoxId != null) {
            order.setPinCode(generatePinCode());
            order.setPinCodeIssuedAt(LocalDateTime.now());
            order.setStorageCodeExpiresAt(LocalDateTime.now().plusHours(12));
            order.setStorageRetrievalBoxId(recoveryBoxId);
            order.setStorageStage(STORAGE_AWAITING_RETRIEVAL);
            OrderResponse response = transition(order, "EXPIRED", actorId, null, note);
            requestStorageRetrievalTask(order);
            notifyStorageStarted(order);
            return response;
        }
        order.setPinCode(null);
        order.setStorageCodeExpiresAt(null);
        order.setStorageRetrievalBoxId(null);
        order.setStorageStage(STORAGE_IN_STORAGE);
        order.setStorageReceivedAt(LocalDateTime.now());
        order.setStorageReceivedBy(actorId);
        order.setStorageReceivedNote(StringUtils.hasText(note) ? note.trim() : null);
        return transition(order, "EXPIRED", actorId, null, note);
    }

    private void freezeOvertimeFee(LockerOrder order) {
        BigDecimal overtime = calculatePickupOvertimeFee(order);
        if (overtime.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        BigDecimal currentExtra = order.getExtraFee() == null ? BigDecimal.ZERO : order.getExtraFee();
        if (currentExtra.compareTo(overtime) < 0) {
            BigDecimal diff = overtime.subtract(currentExtra);
            order.setExtraFee(overtime);
            order.setTotalPrice(order.getTotalPrice().add(diff));
            if (order.getOriginalPrice() != null) {
                order.setOriginalPrice(order.getOriginalPrice().add(diff));
            }
            order.setPaymentStatus("UNPAID");
            order.setPaidAt(null);
        }
    }

    /// Giao (hoặc giao lại) phiếu "mang đồ quá hạn về kho" bên locker-service. Lỗi chỉ ghi log — job quá hạn thử
    /// lại mỗi giờ cho tới khi có phiếu. Trả về true nếu đã có phiếu.
    private boolean requestStorageRetrievalTask(LockerOrder order) {
        if (lockerTaskClient == null || order.getStorageRetrievalBoxId() == null) {
            return false;
        }
        try {
            StoragePlace place = storagePlaceOf(order);
            var response = lockerTaskClient.createStorageRetrievalTask(new StorageRetrievalTaskCommand(
                    order.getId(), order.getOrderCode(), order.getLockerId(), order.getStorageRetrievalBoxId(),
                    boxNumber(order.getStorageRetrievalBoxId()),
                    place == null ? null : place.name(), place == null ? null : place.address(), null,
                    order.getPinCode()));
            Object id = response == null || response.data() == null ? null : response.data().get("id");
            if (id == null) {
                return false;
            }
            order.setStorageRetrievalTicketId(Long.valueOf(String.valueOf(id)));
            // Hạn mã = hạn phiếu bên locker-service (cấu hình "Hạn KTV mang đồ quá hạn về kho").
            Object expires = response.data().get("retrievalCodeExpiresAt");
            if (expires != null) {
                try {
                    order.setStorageCodeExpiresAt(LocalDateTime.parse(String.valueOf(expires)));
                } catch (Exception ignored) {
                    // giữ hạn tạm 12 giờ
                }
            }
            orderRepository.save(order);
            return true;
        } catch (Exception ex) {
            log.warn("Could not give the storage retrieval task of order {}: {}", order.getId(), ex.getMessage());
            return false;
        }
    }

    /// locker-service: KTV đã lấy đồ ra khỏi ô (ô đã nhả) ⇒ "Đang mang về kho". Gọi lại thì bỏ qua.
    @Transactional
    public OrderResponse markStorageRetrieved(Long id, StorageRetrievedNotice notice) {
        LockerOrder order = orderRepository.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("Order", id));
        if ("EXPIRED".equals(order.getStatus()) && !STORAGE_AWAITING_RETRIEVAL.equals(order.getStorageStage())
                && order.getStorageStage() != null) {
            return toResponse(order);
        }
        if (!"EXPIRED".equals(order.getStatus()) || !STORAGE_AWAITING_RETRIEVAL.equals(order.getStorageStage())) {
            throw new BusinessException("ORDER_STORAGE_STAGE_INVALID", "Đơn không ở giai đoạn chờ mang đồ về kho");
        }
        Long technicianId = notice == null ? null : notice.technicianId();
        order.setStorageStage(STORAGE_IN_TRANSIT);
        order.setStorageRetrievedAt(LocalDateTime.now());
        order.setStorageRetrievedBy(technicianId);
        order.setPinCode(null);
        order.setStorageCodeExpiresAt(null);
        if (order.getStorageRetrievalTicketId() == null && notice != null) {
            order.setStorageRetrievalTicketId(notice.reportId());
        }
        // locker-service đã nhả ô: cắt tham chiếu để không nhả nhầm ô đã cấp cho đơn khác.
        order.setSendBoxId(null);
        order.setReceiveBoxId(null);
        order.setSourceBoxId(null);
        LockerOrder saved = orderRepository.save(order);
        addHistory(saved.getId(), "EXPIRED", "EXPIRED", technicianId,
                "KTV đã lấy đồ ra khỏi ô"
                        + (saved.getStorageRetrievalTicketId() != null ? " (phiếu RPT-" + saved.getStorageRetrievalTicketId() + ")" : "")
                        + ", đang mang về quầy");
        StoragePlace place = storagePlaceOf(saved);
        String message = "Đồ của đơn " + saved.getOrderCode() + " đã được lấy ra khỏi tủ và đang mang về kho tại quầy"
                + (place != null && StringUtils.hasText(place.name()) ? " " + place.name() : "")
                + ". Bạn sẽ nhận thông báo khi đồ tới quầy.";
        for (Long userId : storageRecipients(saved)) {
            notifyQuietly(userId, "Đồ đang được mang về quầy", message, "ORDER_STORAGE_IN_TRANSIT", saved.getId());
        }
        publishStatusChanged(saved, "EXPIRED");
        return toResponse(saved);
    }

    /// locker-service: KTV báo đã cho đồ vào kho tại quầy (kèm ảnh) ⇒ "Chờ xác nhận lưu kho". Gọi lại thì bỏ qua.
    @Transactional
    public OrderResponse markStorageDelivered(Long id, StorageRetrievedNotice notice) {
        LockerOrder order = orderRepository.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("Order", id));
        if ("EXPIRED".equals(order.getStatus())
                && (STORAGE_DELIVERED.equals(order.getStorageStage()) || STORAGE_IN_STORAGE.equals(order.getStorageStage()))) {
            return toResponse(order);
        }
        if (!"EXPIRED".equals(order.getStatus()) || !STORAGE_IN_TRANSIT.equals(order.getStorageStage())) {
            throw new BusinessException("ORDER_STORAGE_STAGE_INVALID", "Đơn chưa ở giai đoạn đang mang về kho");
        }
        Long technicianId = notice == null ? null : notice.technicianId();
        order.setStorageStage(STORAGE_DELIVERED);
        order.setStorageDeliveredAt(LocalDateTime.now());
        order.setStorageDeliveredBy(technicianId);
        LockerOrder saved = orderRepository.save(order);
        addHistory(saved.getId(), "EXPIRED", "EXPIRED", technicianId, "KTV đã cho đồ vào kho, chờ admin xác nhận");
        publishStatusChanged(saved, "EXPIRED");
        return toResponse(saved);
    }

    /// locker-service: mã OTP mở ô mới cho KTV (mã cũ hết hạn, đổi KTV). Chỉ khi đồ còn trong ô.
    @Transactional
    public Map<String, Object> renewStorageRetrievalCode(Long id, LocalDateTime expiresAt) {
        LockerOrder order = orderRepository.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("Order", id));
        if (!"EXPIRED".equals(order.getStatus()) || !STORAGE_AWAITING_RETRIEVAL.equals(order.getStorageStage())) {
            throw new BusinessException("ORDER_STORAGE_STAGE_INVALID", "Đồ không còn trong ô — không cấp mã mở ô");
        }
        order.setPinCode(generatePinCode());
        order.setPinCodeIssuedAt(LocalDateTime.now());
        order.setStorageCodeExpiresAt(expiresAt != null ? expiresAt : LocalDateTime.now().plusHours(12));
        LockerOrder saved = orderRepository.save(order);
        addHistory(saved.getId(), "EXPIRED", "EXPIRED", null, "Cấp mã mở ô mới cho KTV mang đồ về kho");
        return Map.of("code", saved.getPinCode(), "expiresAt", saved.getStorageCodeExpiresAt().toString());
    }

    /// Admin xác nhận đã lưu kho (ảnh, ghi chú tuỳ chọn) ⇒ "Đã ở quầy": từ lúc này mới báo khách tới nhận và
    /// trao trả. Nhận cả khi KTV chưa bấm "Đã cho vào kho" (đồ đã tới quầy).
    @Transactional
    public OrderResponse markStorageReceived(Long id, Long adminId) {
        return markStorageReceived(id, adminId, null, null);
    }

    @Transactional
    public OrderResponse markStorageReceived(Long id, Long adminId, String photoUrl, String note) {
        LockerOrder order = orderRepository.findByIdForUpdate(id).orElseThrow(() -> new NotFoundException("Order", id));
        if (!"EXPIRED".equals(order.getStatus())
                || !(STORAGE_IN_TRANSIT.equals(order.getStorageStage()) || STORAGE_DELIVERED.equals(order.getStorageStage()))) {
            throw new BusinessException(
                    "ORDER_STORAGE_NOT_IN_TRANSIT",
                    STORAGE_AWAITING_RETRIEVAL.equals(order.getStorageStage())
                            ? "KTV chưa lấy hàng ra khỏi ô"
                            : "Đơn không ở giai đoạn chờ về kho");
        }
        order.setStorageReceivedPhotoUrl(StringUtils.hasText(photoUrl) ? photoUrl : null);
        order.setStorageReceivedNote(StringUtils.hasText(note) ? note.trim() : null);
        order.setStorageStage(STORAGE_IN_STORAGE);
        order.setStorageReceivedAt(LocalDateTime.now());
        order.setStorageReceivedBy(adminId);
        LockerOrder saved = orderRepository.save(order);
        addHistory(saved.getId(), "EXPIRED", "EXPIRED", adminId,
                "Admin xác nhận đã lưu kho" + (saved.getStorageReceivedNote() != null ? ": " + saved.getStorageReceivedNote() : ""));
        StoragePlace place = storagePlaceOf(saved);
        BigDecimal due = amountDueOf(saved);
        String at = place != null && StringUtils.hasText(place.name()) ? "quầy " + place.name() : "quầy cửa hàng";
        String message = "Đồ của đơn " + saved.getOrderCode() + " đã ở " + at
                + (place != null && StringUtils.hasText(place.address()) ? " (" + place.address() + ")" : "")
                + ". Mời bạn tới nhận, mang theo điện thoại đã đăng ký"
                + (due.signum() > 0 ? " và thanh toán " + formatVnd(due) + " còn thiếu" : "") + ".";
        for (Long userId : storageRecipients(saved)) {
            notifyQuietly(userId, "Đồ đã ở quầy, mời tới nhận", message, "ORDER_STORAGE_READY", saved.getId());
        }
        emailStorageUpdate(saved, "Đồ của đơn " + saved.getOrderCode() + " đã ở quầy, mời bạn tới nhận",
                "Đồ đã ở quầy, mời bạn tới nhận", message, place, due);
        publishStatusChanged(saved, "EXPIRED");
        return toResponse(saved);
    }

    /// Báo khách và người nhận (app + email): đơn quá hạn quá lâu, không lấy tại tủ được nữa; đồ sẽ mang về quầy.
    private void notifyStorageStarted(LockerOrder order) {
        StoragePlace place = storagePlaceOf(order);
        BigDecimal due = amountDueOf(order);
        String at = place != null && StringUtils.hasText(place.name()) ? "quầy " + place.name() : "quầy cửa hàng của tủ";
        String message = "Đơn " + order.getOrderCode() + " đã quá hạn lấy hàng quá lâu nên không lấy tại tủ được nữa. "
                + "Nhân viên sẽ mang đồ về " + at
                + (place != null && StringUtils.hasText(place.address()) ? " (" + place.address() + ")" : "")
                + "; bạn sẽ nhận thông báo khi đồ đã tới quầy để tới nhận"
                + (due.signum() > 0 ? " (cần thanh toán " + formatVnd(due) + " còn thiếu)" : "") + ".";
        for (Long userId : storageRecipients(order)) {
            notifyQuietly(userId, "Đơn quá hạn: đồ sẽ chuyển về quầy", message, "ORDER_EXPIRED", order.getId());
        }
        emailStorageUpdate(order, "Đơn " + order.getOrderCode() + " quá hạn lấy hàng — đồ sẽ chuyển về quầy",
                "Đồ sẽ được chuyển về quầy", message, place, due);
    }

    /// Chủ đơn và người nhận có tài khoản (không trùng nhau).
    private static List<Long> storageRecipients(LockerOrder order) {
        List<Long> ids = new ArrayList<>();
        if (order.getUserId() != null) {
            ids.add(order.getUserId());
        }
        if (order.getReceiverId() != null && !ids.contains(order.getReceiverId())) {
            ids.add(order.getReceiverId());
        }
        return ids;
    }

    /// Thư cho chủ đơn (email tài khoản) và người nhận (email trên đơn), gửi sau commit, không ném lỗi.
    private void emailStorageUpdate(
            LockerOrder order, String subject, String headline, String message, StoragePlace place, BigDecimal due) {
        Long orderId = order.getId();
        String code = order.getOrderCode();
        Long ownerId = order.getUserId();
        String receiverEmail = order.getReceiverEmail();
        String receiverName = order.getReceiverName();
        List<DroneDeliveryEmailTemplate.Detail> details = new ArrayList<>();
        details.add(new DroneDeliveryEmailTemplate.Detail("Mã đơn", code));
        if (place != null && StringUtils.hasText(place.name())) {
            details.add(new DroneDeliveryEmailTemplate.Detail("Quầy nhận đồ", place.name()));
        }
        if (place != null && StringUtils.hasText(place.address())) {
            details.add(new DroneDeliveryEmailTemplate.Detail("Địa chỉ", place.address()));
        }
        if (place != null && StringUtils.hasText(place.contactPhone())) {
            details.add(new DroneDeliveryEmailTemplate.Detail("Điện thoại quầy", place.contactPhone()));
        }
        if (due != null && due.signum() > 0) {
            details.add(new DroneDeliveryEmailTemplate.Detail("Cần thanh toán", formatVnd(due)));
        }
        Runnable send = () -> {
            List<String> sent = new ArrayList<>();
            try {
                var response = ownerId == null ? null : userClient.getUser(ownerId);
                UserSummary owner = response == null ? null : response.data();
                if (owner != null && StringUtils.hasText(owner.email())) {
                    String name = StringUtils.hasText(owner.fullName()) ? owner.fullName().trim() : "bạn";
                    sendStorageEmail(owner.email().trim(), name, code, subject, headline, message, details, owner.language());
                    sent.add(owner.email().trim().toLowerCase());
                }
            } catch (Exception ex) {
                log.warn("Could not email the owner of order {} about storage: {}", orderId, ex.getMessage());
            }
            try {
                if (StringUtils.hasText(receiverEmail) && !sent.contains(receiverEmail.trim().toLowerCase())) {
                    String name = StringUtils.hasText(receiverName) ? receiverName.trim() : "bạn";
                    sendStorageEmail(receiverEmail.trim(), name, code, subject, headline, message, details, null);
                }
            } catch (Exception ex) {
                log.warn("Could not email the receiver of order {} about storage: {}", orderId, ex.getMessage());
            }
        };
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            send.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                send.run();
            }
        });
    }

    private void sendStorageEmail(String email, String name, String code, String subject, String headline,
                                  String message, List<DroneDeliveryEmailTemplate.Detail> details, String language) {
        notificationClient.notifyGuest(new GuestNotification.Request(
                null, email, subject, "Lock.R: " + subject, message,
                DroneDeliveryEmailTemplate.storage(name, code, headline, message, details, STORAGE_EMAIL_FOOTER),
                language));
    }

    static final String STORAGE_EMAIL_FOOTER = "Khi tới quầy, nhân viên sẽ hỏi 4 số cuối điện thoại của bạn và chụp ảnh "
            + "xác nhận lúc trao đồ. Xem bản đồ chỉ đường tới quầy trong mục Đơn tủ của ứng dụng Lock.R.";

    /// Cửa hàng (quầy) của tủ chứa đơn — để báo khách và app hiện bản đồ. null khi không tra được.
    private StoragePlace storagePlaceOf(LockerOrder order) {
        if (storeLookupClient == null) {
            return null;
        }
        Long storeId = order.getStoreId();
        if (storeId == null) {
            LockerInfo locker = lockerInfo(order.getLockerId());
            storeId = locker == null ? null : locker.storeId();
        }
        if (storeId == null) {
            return null;
        }
        try {
            var response = storeLookupClient.getStores(List.of(storeId));
            var stores = response == null ? null : response.data();
            if (stores == null || stores.isEmpty()) {
                return null;
            }
            var store = stores.get(0);
            return new StoragePlace(store.id(), store.name(), store.address(), store.contactPhone(),
                    store.latitude(), store.longitude());
        } catch (Exception ex) {
            log.debug("Store {} lookup failed for the storage place: {}", storeId, ex.getMessage());
            return null;
        }
    }

    // G4: trạng thái ô bên locker-service là bản sao best-effort của đơn
    // (occupy/release nuốt lỗi) nên có thể lệch. Đối soát hai chiều:
    //  - Ô RESERVED/OCCUPIED mà không đơn hoạt động nào tham chiếu → nhả về
    //    AVAILABLE. Riêng RESERVED còn hạn giữ chỗ thì bỏ qua (có thể là đơn
    //    vừa tạo chưa kịp thấy trong snapshot; sweep TTL của locker-service
    //    sẽ xử lý nếu thật sự mồ côi).
    //  - Đơn hoạt động mà ô lại AVAILABLE → giữ/chiếm lại cho khớp (đọc lại
    //    đơn ngay trước khi sửa để tránh đơn vừa hoàn tất).
    @Transactional
    public Map<String, Object> reconcileBoxStates() {
        List<Map<String, Object>> boxes;
        try {
            boxes = lockerClient.listBoxes().data();
        } catch (Exception ex) {
            log.warn("Box reconcile skipped, locker-service unreachable: {}", ex.getMessage());
            return Map.of("skipped", true);
        }
        if (boxes == null) {
            return Map.of("skipped", true);
        }

        List<LockerOrder> activeOrders = new ArrayList<>();
        // AWAITING_DISPATCH: đơn drone giữ ô ở cả tủ gửi lẫn tủ nhận suốt thời gian chờ
        // đội bay; thiếu trạng thái này thì job coi các ô đó là mồ côi và nhả mất.
        for (String status : List.of("INITIALIZED", "AWAITING_DISPATCH", "STORING", "RETURNED")) {
            activeOrders.addAll(orderRepository.findByStatusOrderByCreatedAtDesc(status));
        }
        java.util.Set<Long> heldBoxIds = new java.util.HashSet<>();
        for (LockerOrder order : activeOrders) {
            if (order.getSendBoxId() != null) {
                heldBoxIds.add(order.getSendBoxId());
            }
            if (order.getReceiveBoxId() != null) {
                heldBoxIds.add(order.getReceiveBoxId());
            }
            if (order.getReservedBoxId() != null) {
                heldBoxIds.add(order.getReservedBoxId());
            }
            if (order.getSourceBoxId() != null) {
                heldBoxIds.add(order.getSourceBoxId());
            }
        }

        // Đơn quá hạn đã chuyển sang lưu kho nhưng KTV chưa lấy đồ ra: ô vẫn giữ đồ.
        for (LockerOrder order : orderRepository.findByStatusAndStorageStageOrderByCreatedAtDesc(
                "EXPIRED", STORAGE_AWAITING_RETRIEVAL)) {
            if (order.getStorageRetrievalBoxId() != null) {
                heldBoxIds.add(order.getStorageRetrievalBoxId());
            }
        }

        // Đơn drone đã huỷ nhưng kiện còn nằm trong ô gửi chờ trả cho người gửi.
        for (LockerOrder order : orderRepository
                .findByTypeAndStatusAndParcelDroppedAtIsNotNullAndParcelReturnedAtIsNull("DRONE_DELIVERY", "CANCELED")) {
            if (order.getSourceBoxId() != null) {
                heldBoxIds.add(order.getSourceBoxId());
            }
        }

        LocalDateTime now = LocalDateTime.now();
        Map<Long, String> boxStatusById = new HashMap<>();
        int released = 0;
        for (Map<String, Object> box : boxes) {
            Long boxId = toLong(box.get("id"));
            String status = box.get("status") == null ? "" : String.valueOf(box.get("status"));
            if (boxId == null) {
                continue;
            }
            boxStatusById.put(boxId, status);
            if (heldBoxIds.contains(boxId)) {
                continue;
            }
            boolean orphanOccupied = "OCCUPIED".equalsIgnoreCase(status);
            boolean orphanReserved =
                    "RESERVED".equalsIgnoreCase(status) && reservedHoldExpired(box.get("reservedUntil"), now);
            if (!orphanOccupied && !orphanReserved) {
                continue;
            }
            try {
                lockerClient.releaseBox(boxId);
                released++;
                log.warn("Reconcile: released orphan {} box {}", status, boxId);
            } catch (Exception ex) {
                log.warn("Reconcile: could not release box {}: {}", boxId, ex.getMessage());
            }
        }

        int reclaimed = 0;
        for (LockerOrder order : activeOrders) {
            String freshStatus =
                    orderRepository.findById(order.getId()).map(LockerOrder::getStatus).orElse("");
            boolean shouldOccupy = "STORING".equals(freshStatus) || "RETURNED".equals(freshStatus);
            boolean shouldReserve = "INITIALIZED".equals(freshStatus) || "AWAITING_DISPATCH".equals(freshStatus);
            if (!shouldOccupy && !shouldReserve) {
                continue;
            }
            for (Long boxId : new LinkedHashSet<>(allBoxIdsOf(order))) {
                String currentBoxStatus = boxStatusById.get(boxId);
                boolean needsOccupy = shouldOccupy
                        && ("AVAILABLE".equalsIgnoreCase(currentBoxStatus)
                                || "RESERVED".equalsIgnoreCase(currentBoxStatus));
                boolean needsReserve = shouldReserve && "AVAILABLE".equalsIgnoreCase(currentBoxStatus);
                if (!needsOccupy && !needsReserve) {
                    continue;
                }
                try {
                    if (needsOccupy) {
                        lockerClient.occupyBox(boxId);
                        boxStatusById.put(boxId, "OCCUPIED");
                    } else {
                        lockerClient.reserveBox(
                                boxId, "DRONE_DELIVERY".equals(order.getType()) ? "DRONE" : null);
                        boxStatusById.put(boxId, "RESERVED");
                    }
                    reclaimed++;
                    log.warn("Reconcile: re-held {} box {} for active order {} ({})",
                            currentBoxStatus, boxId, order.getId(), freshStatus);
                } catch (Exception ex) {
                    log.warn("Reconcile: could not re-hold box {} for order {}: {}",
                            boxId, order.getId(), ex.getMessage());
                }
            }
        }
        for (LockerOrder order : orderRepository.findByStatusAndStorageStageOrderByCreatedAtDesc(
                "EXPIRED", STORAGE_AWAITING_RETRIEVAL)) {
            Long boxId = order.getStorageRetrievalBoxId() != null
                    ? order.getStorageRetrievalBoxId()
                    : activeBoxId(order);
            String currentBoxStatus = boxId == null ? null : boxStatusById.get(boxId);
            if (boxId == null
                    || (!"AVAILABLE".equalsIgnoreCase(currentBoxStatus)
                            && !"RESERVED".equalsIgnoreCase(currentBoxStatus))) {
                continue;
            }
            try {
                lockerClient.occupyBox(boxId);
                boxStatusById.put(boxId, "OCCUPIED");
                reclaimed++;
                log.warn("Reconcile: re-held {} box {} for EXPIRED awaiting-retrieval order {}",
                        currentBoxStatus, boxId, order.getId());
            } catch (Exception ex) {
                log.warn("Reconcile: could not re-hold retrieval box {} for order {}: {}",
                        boxId, order.getId(), ex.getMessage());
            }
        }

        if (released > 0 || reclaimed > 0) {
            log.info("Box reconcile done: released={}, reclaimed={}", released, reclaimed);
        }
        return Map.of("releasedBoxes", released, "reclaimedBoxes", reclaimed);
    }

    private Long toLong(Object value) {
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return value == null ? null : Long.parseLong(String.valueOf(value));
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    // Hạn giữ chỗ đã qua (hoặc không có — dữ liệu cũ) thì RESERVED mồ côi mới
    // được nhả; định dạng lạ coi như còn hạn để không release nhầm.
    private boolean reservedHoldExpired(Object reservedUntil, LocalDateTime now) {
        if (reservedUntil == null) {
            return true;
        }
        try {
            return LocalDateTime.parse(String.valueOf(reservedUntil)).isBefore(now);
        } catch (Exception ex) {
            return false;
        }
    }

    /// Nút "Pickup Reminders" ở /admin/scheduler: chạy đúng job cron (gửi nhắc thật), trả số nhắc đã gửi.
    @Transactional
    public Map<String, Object> pickupReminders() {
        return Map.of("reminders", sendPickupReminders());
    }

    private OrderResponse transition(
            LockerOrder order, String newStatus, Long actorId, Long receiveBoxId, String note) {
        String oldStatus = order.getStatus();
        order.setStatus(newStatus.toUpperCase());
        if (Set.of("COMPLETED", "CANCELED", "EXPIRED").contains(order.getStatus())) {
            dropPendingSendExtension(order, actorId);
        }
        // Mọi đường huỷ trong OrderService (khách huỷ, admin/PATCH đổi trạng thái, tự huỷ, báo lỗi ô) đi qua
        // đây: trả lượt mã giảm giá + hoàn điểm thưởng (idempotent).
        if ("CANCELED".equals(order.getStatus()) && !"CANCELED".equalsIgnoreCase(oldStatus)) {
            benefits.releaseBenefits(order);
            // Thư 4/4: đơn gửi hàng ĐÃ THANH TOÁN mà huỷ trước lúc bỏ hàng (khách huỷ, tự huỷ vì không bỏ hàng,
            // báo lỗi ô, admin huỷ) — người nhận đã nhận thư báo có đơn lúc thanh toán nên phải biết không còn
            // hàng tới. Đơn chưa trả tiền chưa từng gửi thư ⇒ huỷ im lặng.
            if ("SEND".equalsIgnoreCase(order.getType()) && "INITIALIZED".equalsIgnoreCase(oldStatus)
                    && order.getPaidAt() != null) {
                emailReceiverAfterCommit(order, "Đơn " + order.getOrderCode() + " gửi cho bạn đã bị hủy",
                        () -> receiverOrderCanceledEmailBody(order, senderName(order)));
            }
        }
        // Đơn drone kết thúc thì chặng giao kết thúc theo. Client hiển thị đơn drone
        // bằng deliveryStage: để nguyên READY_FOR_PICKUP thì đơn khách đã lấy hàng vẫn
        // hiện "Chờ nhận hàng", đơn đã huỷ vẫn hiện "Chờ điều phối".
        if ("DRONE_DELIVERY".equalsIgnoreCase(order.getType())
                && Set.of("COMPLETED", "CANCELED", "EXPIRED").contains(order.getStatus())) {
            order.setDeliveryStage(order.getStatus());
        }
        if (actorId != null && !"COMPLETED".equals(order.getStatus()) && !"CANCELED".equals(order.getStatus())) {
            order.setStaffId(actorId);
        }
        if (receiveBoxId != null) {
            order.setReceiveBoxId(receiveBoxId);
        }
        boolean justCompleted = "COMPLETED".equals(order.getStatus()) && !"COMPLETED".equalsIgnoreCase(oldStatus);
        if (justCompleted && order.getCompletedAt() == null) {
            order.setCompletedAt(LocalDateTime.now());
        }
        LockerOrder saved = orderRepository.save(order);
        addHistory(saved.getId(), oldStatus, saved.getStatus(), actorId, note);
        publishStatusChanged(saved, oldStatus);
        if (justCompleted) {
            publishCompletedAfterCommit(saved);
            if ("DRONE_DELIVERY".equalsIgnoreCase(saved.getType()) && droneParcelIncidentService != null) {
                closeIncidentRedeliveryAfterCommit(saved.getId());
            }
        }
        notifyStatus(saved, oldStatus);
        return toResponse(saved);
    }

    private boolean isRedeliverySourceBoxCredential(LockerOrder order) {
        return "DRONE_DELIVERY".equalsIgnoreCase(order.getType())
                && "AWAITING_DISPATCH".equalsIgnoreCase(order.getStatus())
                && order.getSourceBoxId() != null
                && StringUtils.hasText(order.getPinCode());
    }

    private OrderResponse kioskAccessResponse(LockerOrder order) {
        OrderResponse response = toResponse(order);
        if (isRedeliverySourceBoxCredential(order)) {
            return response.forSourceBoxKioskLookup(order.getSourceLockerId(), order.getSourceBoxId());
        }
        return response;
    }

    private OrderResponse incidentCustodyResponse(DroneParcelIncident incident) {
        return OrderResponse.forIncidentCustody(
                incident.getOrderId(),
                incident.getIncidentCode(),
                incident.getRecoveryLockerId(),
                incident.getRecoveryBoxId(),
                incident.getRecoveryBoxPin());
    }

    private int resolveRentalDurationHours(LockerOrder order) {
        if (order.getRentalDurationHours() != null && order.getRentalDurationHours() > 0) {
            return clampRentalDurationHours(order.getRentalDurationHours());
        }
        if (order.getCreatedAt() != null && order.getPickupDeadline() != null) {
            long inferred = ChronoUnit.HOURS.between(order.getCreatedAt(), order.getPickupDeadline());
            if (inferred > 0) {
                return clampRentalDurationHours(Math.toIntExact(inferred));
            }
        }
        return 1;
    }

    private int clampRentalDurationHours(int hours) {
        return Math.max(1, Math.min(rules.rentalMaxHours(), hours));
    }

    private void assertAccessCredentialActive(LockerOrder order) {
        if (!isStorageRetrievalCode(order)) {
            if (isRedeliverySourceBoxCredential(order)) {
                return;
            }
            if (!Set.of("INITIALIZED", "STORING", "RETURNED").contains(order.getStatus())) {
                throw new BusinessException("INVALID_ACCESS_CODE", "Access code is no longer active");
            }
        }
    }

    private Long resolveAndReserveSendBox(CreateOrderRequest request) {
        Long boxId = request.sendBoxId();
        if ((boxId == null) && request.boxIds() != null && !request.boxIds().isEmpty()) {
            boxId = request.boxIds().iterator().next();
        }
        if (boxId != null) {
            try {
                lockerClient.reserveBox(boxId, null);
            } catch (Exception ex) {
                throw unwrapDownstreamError(ex, "BOX_RESERVE_FAILED", "Could not reserve box " + boxId);
            }
        }
        return boxId;
    }

    /**
     * Locker-service business errors (e.g. DRONE_CELL_RESTRICTED) arrive here as a
     * FeignException wrapped in the circuit breaker's NoFallbackAvailableException,
     * which the global handler would surface as a blank 500. Unwrap the original
     * 4xx code/message so the client gets the real reason.
     */
    private RuntimeException unwrapDownstreamError(Exception ex, String fallbackCode, String fallbackMessage) {
        Throwable current = ex;
        while (current != null) {
            if (current instanceof feign.FeignException feignEx
                    && feignEx.status() >= 400
                    && feignEx.status() < 500) {
                try {
                    com.fasterxml.jackson.databind.JsonNode body =
                            new com.fasterxml.jackson.databind.ObjectMapper().readTree(feignEx.contentUTF8());
                    return new BusinessException(
                            body.path("code").asText(fallbackCode),
                            body.path("message").asText(fallbackMessage));
                } catch (Exception parseFailure) {
                    return new BusinessException(fallbackCode, fallbackMessage);
                }
            }
            current = current.getCause();
        }
        return ex instanceof RuntimeException runtime ? runtime : new RuntimeException(ex);
    }

    private BigDecimal saveDetailsAndCalculate(Long orderId, CreateOrderRequest request) {
        if (request.items() != null && !request.items().isEmpty()) {
            return saveItemDetails(orderId, request.items(), request.estimatedWeight());
        }
        return BigDecimal.ZERO;
    }

    private BigDecimal saveItemDetails(Long orderId, List<OrderItemRequest> items, BigDecimal defaultQuantity) {
        BigDecimal total = BigDecimal.ZERO;
        for (OrderItemRequest item : items) {
            BigDecimal quantity = item.quantity() == null ? (defaultQuantity == null ? BigDecimal.ONE : defaultQuantity) : item.quantity();
            BigDecimal price = rules.storageItemFee().multiply(quantity); // phí lưu trữ mỗi món (admin cấu hình)
            saveDetail(orderId, item.serviceId(), quantity, price, item.description());
            total = total.add(price);
        }
        return total;
    }

    private void saveDetail(Long orderId, Long serviceId, BigDecimal quantity, BigDecimal price, String description) {
        OrderDetail detail = new OrderDetail();
        detail.setOrderId(orderId);
        detail.setServiceId(serviceId);
        detail.setQuantity(quantity);
        detail.setPrice(price == null ? BigDecimal.ZERO : price);
        detail.setDescription(description);
        detailRepository.save(detail);
    }

    private void releaseBoxes(LockerOrder order) {
        Set<Long> boxIds = new LinkedHashSet<>();
        boxIds.add(order.getSendBoxId());
        boxIds.add(order.getReceiveBoxId());
        boxIds.add(order.getReservedBoxId());
        boxIds.add(order.getSourceBoxId());
        for (Long boxId : boxIds) {
            if (boxId != null) {
                lockerClient.releaseBox(boxId);
            }
        }
    }

    // Cell state is a best-effort mirror of the physical cabinet: an occupy
    // failure (e.g. legacy box already OCCUPIED) must not abort the order flow.
    private void occupyBoxQuietly(Long boxId) {
        if (boxId == null) {
            return;
        }
        try {
            lockerClient.occupyBox(boxId);
        } catch (Exception ex) {
            log.warn("Could not occupy box {}: {}", boxId, ex.getMessage());
        }
    }

    private BigDecimal calculatePickupOvertimeFee(LockerOrder order) {
        // Ô đang có sự cố (khách không lấy được đồ): đồng hồ phí dừng ở lúc báo sự cố.
        LocalDateTime incidentAt = OrderAccessPolicy.hasOpenBoxIncident(order) ? order.getBoxIncidentOpenedAt() : null;
        LocalDateTime now = incidentAt != null && incidentAt.isBefore(LocalDateTime.now()) ? incidentAt : LocalDateTime.now();
        if (order.getPickupDeadline() == null || !now.isAfter(order.getPickupDeadline())) {
            return BigDecimal.ZERO;
        }
        // Đơn đã kết thúc: phí quá hạn đã chốt, không tính tiếp theo đồng hồ.
        if ("COMPLETED".equals(order.getStatus()) || "CANCELED".equals(order.getStatus())
                || "EXPIRED".equals(order.getStatus())) {
            return order.getExtraFee() == null ? BigDecimal.ZERO : order.getExtraFee();
        }
        // Nếu đơn đã thanh toán xong và đang trong thời gian ân hạn (grace period) để lấy đồ:
        // đóng băng phí quá giờ tại mức hiện tại, không lũy kế thêm tiền trong lúc khách mở ô.
        int graceMinutes = rules.overtimeGracePeriodMinutes();
        if (incidentAt == null && graceMinutes > 0 && order.getPaidAt() != null
                && "PAID".equalsIgnoreCase(order.getPaymentStatus())) {
            if (LocalDateTime.now().isBefore(order.getPaidAt().plusMinutes(graceMinutes))) {
                return order.getExtraFee() == null ? BigDecimal.ZERO : order.getExtraFee();
            }
        }
        long minutes = Math.max(0, ChronoUnit.MINUTES.between(order.getPickupDeadline(), now));
        if (isRentalOrder(order)) {
            return rentalOvertimeFee(order, minutes);
        }
        long hours = minutes / 60;
        BigDecimal raw = BigDecimal.valueOf(hours * rules.overtimeFeePerHour());
        // Trần % tính trên giá CHƯA giảm: mã giảm giá/điểm thưởng không làm giảm (hay xoá hẳn, với đơn 0đ)
        // phí quá hạn. Phí quá hạn đã cộng vào giá trước đó không tính vào gốc, không thì trần tự tăng sau
        // mỗi lần tính.
        BigDecimal currentExtra = order.getExtraFee() == null ? BigDecimal.ZERO : order.getExtraFee();
        BigDecimal pendingExt = order.getPendingExtensionFee() == null ? BigDecimal.ZERO : order.getPendingExtensionFee();
        BigDecimal priceBase = (order.getOriginalPrice() != null && order.getOriginalPrice().signum() > 0
                ? order.getOriginalPrice()
                : order.getTotalPrice() == null ? BigDecimal.ZERO : order.getTotalPrice())
                .subtract(currentExtra)
                .subtract(pendingExt)
                .max(BigDecimal.ZERO);
        BigDecimal percentageCap =
                priceBase.multiply(BigDecimal.valueOf(rules.maxOvertimePercent())).divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP);
        return raw.min(rules.maxOvertimeFee()).min(percentageCap);
    }

    /// Ở quá hạn thuê tính như thuê thêm: mỗi giờ đã bắt đầu tính trọn giờ, theo giá thuê của loại ô ×
    /// tỉ lệ admin đặt (≥ 100%) — không bao giờ rẻ hơn gia hạn. Không áp trần phí quá hạn của đơn gửi hàng.
    private BigDecimal rentalOvertimeFee(LockerOrder order, long minutesOver) {
        long hours = (minutesOver + 59) / 60;
        if (hours <= 0) {
            return BigDecimal.ZERO;
        }
        BigDecimal hourly = rules.rentalRate(cellTypeOfRental(order))
                .multiply(BigDecimal.valueOf(rules.rentalOvertimeRatePercent()))
                .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP)
                .max(BigDecimal.valueOf(rules.overtimeFeePerHour()));
        return hourly.multiply(BigDecimal.valueOf(hours));
    }

    private static boolean isRentalOrder(LockerOrder order) {
        return "RENTAL".equalsIgnoreCase(order.getType()) || "RENTAL".equalsIgnoreCase(order.getServiceCategory());
    }

    /// Gia hạn lúc sự cố còn mở sẽ tính lại giờ từ hạn cũ, bỏ qua mốc dừng phí ⇒ chặn cả khi ô mới chờ kiểm tra.
    private static void assertNoOpenBoxIncident(LockerOrder order) {
        if (OrderAccessPolicy.hasOpenBoxIncident(order)) {
            throw new BusinessException("ORDER_BOX_INCIDENT_OPEN",
                    "Ô của đơn đang chờ KTV xử lý sự cố — phí quá giờ đang tạm dừng nên chưa cần gia hạn. "
                            + "Lock.R sẽ báo khi KTV xử lý xong.",
                    HttpStatus.CONFLICT);
        }
    }

    private static void assertNoBlockingBoxIncident(LockerOrder order) {
        if (OrderAccessPolicy.boxIncidentBlocksAccess(order)) {
            throw new BusinessException("ORDER_BOX_INCIDENT_OPEN",
                    "Ô của đơn đang chờ KTV xử lý sự cố — đồ vẫn được giữ trong ô và phí quá giờ đang tạm dừng. "
                            + "Lock.R sẽ báo khi lấy được đồ.",
                    HttpStatus.CONFLICT);
        }
    }

    /// Đơn EXPIRED: đồ đã dời khỏi tủ vào kho tại quầy. Khách không tự đóng đơn được (đồ chưa tới tay) —
    /// vẫn trả phí trong app được, rồi tới quầy nhận; nhân viên đóng đơn bằng trao trả có xác minh.
    private static void assertNotInStorage(LockerOrder order) {
        if ("EXPIRED".equalsIgnoreCase(order.getStatus())) {
            throw new BusinessException(
                    "ORDER_IN_STORAGE_PICKUP_AT_COUNTER",
                    "Đồ đã được chuyển vào kho. Vui lòng tới quầy để nhận, mang theo điện thoại đã đăng ký.");
        }
    }

    private void validateStatus(LockerOrder order, Set<String> statuses) {
        if (!statuses.contains(order.getStatus())) {
            throw new BusinessException("ORDER_STATUS_INVALID", "Order status does not allow this action");
        }
    }

    /**
     * Chặn khách bỏ hàng / bắt đầu thuê khi đơn có phí (&gt;0) mà chưa thanh toán.
     * Đơn miễn phí (totalPrice = 0/null) luôn được phép. Có thể tắt bằng cấu hình
     * {@code app.order.require-payment-before-drop=false}.
     */
    private void assertPaidBeforeDrop(LockerOrder order) {
        if (!rules.requirePaymentBeforeDrop()) {
            return;
        }
        if (!isOrderPaid(order)) {
            throw new BusinessException(
                    "ORDER_UNPAID",
                    "Vui lòng thanh toán đơn trước khi bỏ hàng vào tủ.");
        }
    }

    private boolean staleUnpaid(LockerOrder order, LocalDateTime cutoffUnpaid) {
        return "INITIALIZED".equalsIgnoreCase(order.getStatus())
                && !isOrderPaid(order)
                && order.getCreatedAt() != null
                && order.getCreatedAt().isBefore(cutoffUnpaid);
    }

    /// Chạy `work` trong một giao dịch riêng (F3-G33). Không có transaction manager (unit test dựng tay) thì chạy thẳng.
    private void inTransaction(Runnable work) {
        if (transactionManager == null) {
            work.run();
            return;
        }
        new org.springframework.transaction.support.TransactionTemplate(transactionManager)
                .executeWithoutResult(status -> work.run());
    }

    private boolean isOrderPaid(LockerOrder order) {
        if ("PAID".equalsIgnoreCase(order.getPaymentStatus())) {
            return true;
        }
        // Gia hạn giữ hàng chưa trả chỉ là phần người gửi muốn mua thêm: không làm đơn thành "chưa trả" (người
        // nhận vẫn lấy hàng, đơn không bị tự huỷ vì chưa thanh toán).
        BigDecimal total = order.getTotalPrice() == null || order.getPendingExtensionFee() == null
                ? order.getTotalPrice()
                : order.getTotalPrice().subtract(order.getPendingExtensionFee());
        if (total == null || total.compareTo(BigDecimal.ZERO) <= 0) {
            return true;
        }
        BigDecimal pa = order.getPaidAmount();
        return pa != null && pa.compareTo(total) >= 0;
    }

    private void assertPaidBeforeStorageCompletion(LockerOrder order) {
        if (!rules.requirePaymentBeforeDrop()) {
            return;
        }
        if (!isOrderPaid(order)) {
            throw new BusinessException(
                    "ORDER_UNPAID",
                    "Vui lòng thanh toán đơn trước khi kết thúc thuê/trả ô.");
        }
    }

    /// Mở ô bằng mã Bluetooth theo đơn (F3-G11): cùng điều kiện thanh toán như tra mã PIN/QR
    /// (`getByAccess`) — ném `ORDER_UNPAID` / `DRONE_PAYMENT_REQUIRED_BEFORE_PICKUP`.
    public void assertPaidBeforeAccess(LockerOrder order) {
        assertPaidBeforePickup(order);
    }

    /// Tra mã ở kiosk / Pi (`by-access`): đơn chờ lấy hàng (không phải thuê ô, không phải drone) còn nợ phí thì trả về
    /// đơn kèm `accessBlockReason` (`OVERTIME_FEE_UNPAID` / `ORDER_UNPAID`) thay vì báo lỗi. Trước đây khi phí quá hạn đã
    /// được chốt (đơn chuyển UNPAID) mà chưa trả, tra mã ném `ORDER_UNPAID`: iot-service coi như mã sai — kiosk báo
    /// "Mã không hợp lệ", tính vào chống dò mã và không cho trả phí tại kiosk (F2-G19). Ô vẫn không mở vì có lý do chặn.
    private void assertCodeLookupAllowed(LockerOrder order) {
        if (awaitingPickupWithBlockReason(order)) {
            return;
        }
        assertPaidBeforePickup(order);
    }

    private boolean awaitingPickupWithBlockReason(LockerOrder order) {
        return !isRentalOrder(order)
                && !"DRONE_DELIVERY".equalsIgnoreCase(order.getType())
                && ("STORING".equalsIgnoreCase(order.getStatus()) || "RETURNED".equalsIgnoreCase(order.getStatus()))
                && accessBlockReason(order) != null;
    }

    /// Lý do mã của đơn tạm chưa mở được ô, tính đúng như `accessBlockReason` của `/internal/orders/by-access`.
    public String accessBlockReason(LockerOrder order) {
        return OrderAccessPolicy.blockReason(order, rules, LocalDateTime.now(), calculatePickupOvertimeFee(order));
    }

    /// Mã của đơn EXPIRED chờ KTV lấy đồ là OTP mở ô của KTV, còn hạn thì dùng được (không đòi phí của khách).
    private static boolean isStorageRetrievalCode(LockerOrder order) {
        return "EXPIRED".equals(order.getStatus())
                && STORAGE_AWAITING_RETRIEVAL.equals(order.getStorageStage())
                && order.getStorageCodeExpiresAt() != null
                && LocalDateTime.now().isBefore(order.getStorageCodeExpiresAt());
    }

    private void assertPaidBeforePickup(LockerOrder order) {
        if (isStorageRetrievalCode(order)) {
            return;
        }
        if ("DRONE_DELIVERY".equalsIgnoreCase(order.getType())) {
            if (!"READY_FOR_PICKUP".equalsIgnoreCase(order.getDeliveryStage())) {
                return;
            }
            if (!"PAID".equalsIgnoreCase(order.getPaymentStatus())) {
                throw new BusinessException(
                        "DRONE_PAYMENT_REQUIRED_BEFORE_PICKUP",
                        "Vui lòng thanh toán đơn drone trước khi mở tủ nhận hàng.");
            }
            return;
        }
        if (!isOrderPaid(order)) {
            throw new BusinessException(
                    "ORDER_UNPAID",
                    "Vui lòng thanh toán phụ phí quá hạn trước khi nhận hàng.");
        }
    }

    private void assertDroneCancelable(LockerOrder order) {
        if (!"DRONE_DELIVERY".equalsIgnoreCase(order.getType())) {
            return;
        }
        // Người gửi huỷ được tới khi KTV drone đã cầm kiện (PICKED_UP); sau đó chỉ đội bay
        // hoặc admin đóng đơn.
        String stage = order.getDeliveryStage() == null ? "" : order.getDeliveryStage().toUpperCase();
        if (!"AWAITING_DISPATCH".equals(stage) && !"PICKUP_ASSIGNED".equals(stage)) {
            throw new BusinessException(
                    "DRONE_ORDER_STATUS_INVALID",
                    "Drone order can only be canceled before the technician has picked up the parcel.");
        }
    }

    private void assertOwner(LockerOrder order, Long userId) {
        if (userId == null || !userId.equals(order.getUserId())) {
            throw new BusinessException("ORDER_FORBIDDEN", "Order does not belong to user");
        }
    }

    private Long activeBoxId(LockerOrder order) {
        return firstNonNull(firstNonNull(order.getSendBoxId(), order.getReceiveBoxId()), order.getReservedBoxId());
    }

    private boolean shouldAutoCancelAfterFault(LockerOrder order) {
        return "INITIALIZED".equalsIgnoreCase(order.getStatus())
                && !isOrderPaid(order);
    }

    /// Đơn gửi hàng đã bỏ hàng (`STORING`): chỉ người nhận lấy hàng và chốt "đã lấy". Người gửi chốt thay sẽ đóng
    /// đơn, nhả ô trong khi kiện còn bên trong. Đơn tự gửi cũ (người nhận = người gửi) vẫn chốt được.
    private static void assertSenderDoesNotCompleteHandedOverParcel(LockerOrder order, Long userId) {
        boolean handedOver = "SEND".equalsIgnoreCase(order.getType()) && "STORING".equalsIgnoreCase(order.getStatus());
        boolean senderOnly = userId != null && userId.equals(order.getUserId())
                && !userId.equals(order.getReceiverId()) && !userId.equals(order.getReceiverUserId());
        if (handedOver && senderOnly) {
            throw new BusinessException("ORDER_FORBIDDEN",
                    "Hàng đã bàn giao cho người nhận — chỉ người nhận lấy hàng và xác nhận đã lấy.",
                    HttpStatus.FORBIDDEN);
        }
    }

    private void assertOwnerOrReceiver(LockerOrder order, Long userId) {
        if (userId == null
                || userId.equals(order.getUserId())
                || userId.equals(order.getReceiverId())) {
            return;
        }
        throw new BusinessException("ORDER_FORBIDDEN", "Order does not belong to user");
    }

    private LockerOrder find(Long id) {
        return orderRepository.findById(id).orElseThrow(() -> new NotFoundException("Order", id));
    }

    private OrderSummary toSummary(LockerOrder order) {
        return new OrderSummary(order.getId(), order.getUserId(), order.getStatus(), order.getTotalPrice(), order.getType(),
                order.getOrderCode(), OrderAccessPolicy.boxIncidentBlocksAccess(order),
                paidAmountOf(order), amountDue(order));
    }

    private OrderResponse toResponse(LockerOrder order) {
        return toResponse(order, historyRepository.findByOrderIdOrderByCreatedAtAscIdAsc(order.getId()));
    }

    /// `historyOldestFirst`: lịch sử trạng thái của đơn, cũ → mới — để dựng mốc thời gian.
    private OrderResponse toResponse(LockerOrder order, List<OrderStatusHistory> historyOldestFirst) {
        List<OrderDetailResponse> details =
                detailRepository.findByOrderId(order.getId()).stream()
                        .map(d -> new OrderDetailResponse(d.getServiceId(), d.getQuantity(), d.getPrice(), d.getDescription()))
                        .toList();
        int extendedHours = OrderDetailViews.extendedHours(historyOldestFirst);
        Integer initialDurationHours = OrderDetailViews.initialDurationHours(
                order.getRentalDurationHours(), extendedHours);
        BigDecimal overtimeFee = calculatePickupOvertimeFee(order);
        return new OrderResponse(
                order.getId(),
                order.getOrderCode(),
                order.getUserId(),
                order.getReceiverId(),
                order.getLockerId(),
                order.getSendBoxId(),
                order.getReceiveBoxId(),
                order.getStoreId(),
                order.getStaffId(),
                order.getType(),
                order.getServiceCategory(),
                order.getStatus(),
                order.getDeliveryStage(),
                // Đơn EXPIRED: mã (nếu có) là OTP mở ô của KTV — không trả cho khách.
                "EXPIRED".equals(order.getStatus()) ? null : order.getPinCode(),
                "EXPIRED".equals(order.getStatus()) ? null : qrTokenService.issue(order.getId(), order.getPinCode()),
                order.getActualWeight(),
                order.getWeightUnit(),
                order.getExtraFee(),
                order.getDiscount(),
                order.getTotalPrice(),
                order.getOriginalPrice(),
                order.getPromotionCode(),
                order.getAppliedPromotionCodes(),
                nextAction(order),
                nextActionMessage(order),
                paymentRequired(order),
                order.getPaymentStatus(),
                OrderNextActions.overdue(order, LocalDateTime.now()),
                order.getPickupDeadline(),
                order.getReturnedAt(),
                order.getCompletedAt(),
                order.getCreatedAt(),
                order.getUpdatedAt(),
                details,
                order.getReceiverName(),
                order.getReceiverPhone(),
                order.getReceiverEmail(),
                order.getCustomerNote(),
                order.getDeliveryAddress(),
                order.getRentalDurationHours(),
                OrderAccessPolicy.blockReason(order, rules, LocalDateTime.now(), overtimeFee),
                overtimeFee,
                paidAmountOf(order),
                amountDueOf(order),
                OrderDetailViews.milestones(order, historyOldestFirst),
                OrderDetailViews.parcel(order),
                order.getPaidAt(),
                order.getDropOpenedAt(),
                order.getIntendedReceiveAt(),
                order.getDelegateName(),
                order.getDelegatePhone(),
                order.getDelegateNote(),
                order.getDelegatedAt(),
                order.getSourceLockerId(),
                order.getDestinationLockerId(),
                order.getRouteDistanceMeters(),
                order.getParcelDroppedAt(),
                order.getParcelReturnedAt(),
                order.getDeliveryBlockReason(),
                DroneFailureReasons.label(order.getDeliveryBlockReason()),
                order.getDeliveryBlockReason() == null ? null : order.getDeliveryBlockedAt(),
                order.getFailureReason(),
                DroneFailureReasons.label(order.getFailureReason()),
                order.getFailureReason() == null ? null : order.getFailedAt(),
                order.getPointsUsed() == null ? 0 : order.getPointsUsed(),
                order.getPointsDiscount() == null ? BigDecimal.ZERO : order.getPointsDiscount(),
                overtimeRatePerHour(order),
                !isRentalOrder(order),
                OrderAccessPolicy.hasOpenBoxIncident(order) ? order.getBoxIncidentOpenedAt() : null,
                dronePickupCode(order),
                order.getPendingExtensionHours(),
                order.getPendingExtensionFee(),
                extendedHours > 0 ? extendedHours : null,
                initialDurationHours,
                "EXPIRED".equals(order.getStatus()) ? order.getStorageStage() : null,
                "EXPIRED".equals(order.getStatus()) ? storagePlaceOf(order) : null,
                order.getRentalCellType());
    }

    /// Chỉ khi KTV chưa cầm kiện: sau đó mã không còn dùng vào việc gì.
    private String dronePickupCode(LockerOrder order) {
        if (dronePickupRepository == null || !"DRONE_DELIVERY".equals(order.getType())
                || !"AWAITING_DISPATCH".equals(order.getStatus()) || order.getId() == null) {
            return null;
        }
        return dronePickupRepository.findByOrderId(order.getId())
                .filter(pickup -> !com.huynqb.laundrylocker.order.model.DronePickup.PICKED_UP.equals(pickup.getStatus())
                        && !com.huynqb.laundrylocker.order.model.DronePickup.CANCELED.equals(pickup.getStatus())
                        && !com.huynqb.laundrylocker.order.model.DronePickup.FAILED.equals(pickup.getStatus()))
                .map(com.huynqb.laundrylocker.order.model.DronePickup::getPickupCode)
                .orElse(null);
    }

    /// Đơn giá mỗi giờ quá hạn hiển thị cho khách. Đơn thuê chỉ tra loại ô khi đơn có hạn (đã bắt đầu thuê).
    private BigDecimal overtimeRatePerHour(LockerOrder order) {
        if (!isRentalOrder(order) || order.getPickupDeadline() == null
                || "COMPLETED".equals(order.getStatus()) || "CANCELED".equals(order.getStatus())) {
            return BigDecimal.valueOf(rules.overtimeFeePerHour());
        }
        return rentalOvertimeFee(order, 60);
    }

    private static BigDecimal paidAmountOf(LockerOrder order) {
        return order.getPaidAmount() == null ? BigDecimal.ZERO : order.getPaidAmount();
    }

    /// Phần còn phải trả = tổng hiện tại trừ phần đã trả, không âm.
    private static BigDecimal amountDueOf(LockerOrder order) {
        BigDecimal total = order.getTotalPrice() == null ? BigDecimal.ZERO : order.getTotalPrice();
        BigDecimal due = total.subtract(paidAmountOf(order));
        return due.compareTo(BigDecimal.ZERO) > 0 ? due : BigDecimal.ZERO;
    }

    private DroneDeliveryOrderResponse toDroneDeliveryResponse(LockerOrder order) {
        return new DroneDeliveryOrderResponse(
                order.getId(),
                order.getOrderCode(),
                order.getUserId(),
                firstNonNull(order.getReceiverUserId(), order.getReceiverId()),
                firstNonNull(order.getDestinationLockerId(), order.getLockerId()),
                firstNonNull(order.getReservedBoxId(), order.getSendBoxId()),
                order.getType(),
                order.getStatus(),
                order.getDeliveryStage(),
                order.getPaymentStatus(),
                order.getParcelWeightGrams(),
                order.getDescription(),
                order.getTotalPrice(),
                order.getCreatedAt(),
                order.getUpdatedAt(),
                order.getFulfillmentMode(),
                null,
                null,
                null,
                null,
                order.getSourceLockerId(),
                null);
    }

    private OrderRatingResponse toRating(OrderRating rating) {
        return new OrderRatingResponse(rating.getId(), rating.getOrderId(), rating.getUserId(), rating.getRating(), rating.getComment(), rating.getCreatedAt(),
                rating.getAdminReply(), rating.getRepliedAt());
    }

    private OrderComplaintResponse toComplaint(OrderComplaint complaint) {
        return new OrderComplaintResponse(
                complaint.getId(), complaint.getOrderId(), complaint.getUserId(), complaint.getType(), complaint.getDescription(), complaint.getStatus(), complaint.getCreatedAt());
    }

    private String nextAction(LockerOrder order) {
        return OrderNextActions.nextAction(order);
    }

    private String nextActionMessage(LockerOrder order) {
        return OrderNextActions.nextActionMessage(order);
    }

    private boolean paymentRequired(LockerOrder order) {
        return OrderNextActions.paymentRequired(order);
    }

    private String statusDescription(String status) {
        return switch (status) {
            case "INITIALIZED" -> "Order created";
            case "AWAITING_DISPATCH" -> "Awaiting drone dispatch";
            case "STORING" -> "Items stored in locker";
            case "COMPLETED" -> "Completed";
            case "CANCELED" -> "Canceled";
            case "EXPIRED" -> "Pickup overdue, items moved to storage";
            default -> status;
        };
    }

    private void addHistory(Long orderId, String oldStatus, String newStatus, Long actorId, String note) {
        OrderStatusHistory history = new OrderStatusHistory();
        history.setOrderId(orderId);
        history.setOldStatus(oldStatus);
        history.setNewStatus(newStatus);
        history.setChangedByUserId(actorId);
        history.setNote(note);
        historyRepository.save(history);
    }

    private void publishStatusChanged(LockerOrder order, String oldStatus) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("orderId", order.getId());
        payload.put("orderCode", order.getOrderCode());
        payload.put("userId", order.getUserId());
        // F1-G22 — người nhận có tài khoản cũng được báo realtime ("Hàng chờ nhận" / "Chi tiết đơn nhận" tự cập nhật
        // khi đơn hoàn tất, huỷ, quá hạn…); trước đây chỉ người đặt nhận được.
        Long receiverUserId = order.getReceiverUserId() != null ? order.getReceiverUserId() : order.getReceiverId();
        if (receiverUserId != null && !receiverUserId.equals(order.getUserId())) {
            payload.put("receiverUserId", receiverUserId);
        }
        payload.put("oldStatus", oldStatus);
        payload.put("newStatus", order.getStatus());
        payload.put("status", order.getStatus());
        payload.put("type", order.getType());
        payload.put("paymentStatus", order.getPaymentStatus());
        publish(DomainEventNames.ORDER_STATUS_CHANGED, order, payload);
    }

    /// `order.completed` — mọi đường hoàn tất đơn đều đi qua transition() nên chỉ phát ở đây. Bên
    /// nhận (loyalty cộng điểm) chống trùng theo orderId. Phát sau khi giao dịch commit để đơn bị
    /// rollback không sinh sự kiện. Số tiền chỉ nằm ở sự kiện này, không thêm vào
    /// order.status.changed (sự kiện đó dùng cho cập nhật realtime trên app/web).
    /// Sau khi đơn hoàn tất đã commit: lỗi khi đóng sự cố không được làm rollback việc khách đã lấy hàng.
    private void closeIncidentRedeliveryAfterCommit(Long orderId) {
        Runnable close = () -> {
            try {
                droneParcelIncidentService.onRedeliveryOrderCompleted(orderId);
            } catch (RuntimeException ex) {
                log.warn("Could not close redelivery of incident for order {}: {}", orderId, ex.getMessage());
            }
        };
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            close.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                close.run();
            }
        });
    }

    private void publishCompletedAfterCommit(LockerOrder order) {
        Map<String, Object> payload = new HashMap<>();
        payload.put("orderId", order.getId());
        payload.put("orderCode", order.getOrderCode());
        payload.put("userId", order.getUserId());
        payload.put("type", order.getType());
        payload.put("paidAmount", paidAmountOf(order));
        payload.put("totalPrice", order.getTotalPrice() == null ? BigDecimal.ZERO : order.getTotalPrice());
        payload.put("paymentStatus", order.getPaymentStatus());
        payload.put("completedAt", order.getCompletedAt() == null ? null : order.getCompletedAt().toString());
        Runnable send = () -> publish(DomainEventNames.ORDER_COMPLETED, order, payload);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            send.run();
            return;
        }
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                send.run();
            }
        });
    }

    private void notifyStatus(LockerOrder order, String oldStatus) {
        String[] text = statusNotification(order);
        if (text == null) {
            return;
        }
        try {
            notificationClient.requestNotification(
                    new NotificationRequest(order.getUserId(), text[0], text[1], "ORDER_STATUS", order.getId(), "ORDER"));
        } catch (Exception ex) {
            log.warn("Could not call notification-service for order {}: {}", order.getId(), ex.getMessage());
        }
    }

    /// {tiêu đề, nội dung} báo cho chủ đơn khi đổi trạng thái; null khi bước đó đã có thông báo riêng
    /// (gửi hàng vào ô → "Đã gửi hàng vào tủ", quá hạn → "Đồ đã chuyển vào kho").
    static String[] statusNotification(LockerOrder order) {
        String code = order.getOrderCode();
        boolean rental = "RENTAL".equalsIgnoreCase(order.getType());
        return switch (String.valueOf(order.getStatus())) {
            case "STORING" -> rental
                    ? new String[] {"Bắt đầu thuê ô",
                            "Đơn thuê " + code + " đã bắt đầu. Dùng mã của đơn để mở ô nhiều lần tới khi hết giờ."}
                    : "SEND".equalsIgnoreCase(order.getType()) ? null
                    : new String[] {"Đã cất đồ vào tủ", "Đồ của đơn " + code + " đã được cất vào ô."};
            case "COMPLETED" -> new String[] {"Đơn hàng hoàn tất",
                    "Đơn " + code + " đã hoàn tất. Cảm ơn bạn đã dùng Lock.R!"};
            case "CANCELED" -> new String[] {"Đơn hàng đã huỷ", "Đơn " + code + " đã được huỷ."
                    + ("PAID".equalsIgnoreCase(order.getPaymentStatus())
                            || "REFUND_PENDING".equalsIgnoreCase(order.getPaymentStatus())
                            ? " Khoản đã thanh toán sẽ được hoàn theo chính sách hoàn tiền." : "")};
            case "EXPIRED" -> null;
            default -> new String[] {"Cập nhật đơn hàng", "Đơn " + code + " đã được cập nhật trạng thái."};
        };
    }

    private void publish(String eventName, LockerOrder order, Map<String, Object> payload) {
        try {
            Map<String, Object> enriched = payload != null ? new HashMap<>(payload) : new HashMap<>();
            if (order != null) {
                if (order.getLockerId() != null) {
                    enriched.putIfAbsent("lockerId", order.getLockerId());
                }
                if (order.getSourceLockerId() != null) {
                    enriched.putIfAbsent("sourceLockerId", order.getSourceLockerId());
                }
                if (order.getDestinationLockerId() != null) {
                    enriched.putIfAbsent("destinationLockerId", order.getDestinationLockerId());
                }
            }
            rabbitTemplate.convertAndSend(
                    DomainEventNames.EXCHANGE,
                    eventName,
                    DomainEvent.of(eventName, "order-service", enriched));
        } catch (AmqpException ex) {
            log.warn("Could not publish {} for order {}: {}", eventName, order.getId(), ex.getMessage());
        }
    }

    private String generatePinCode() {
        return String.format("%06d", RANDOM.nextInt(1_000_000));
    }

    private String generateOrderCode() {
        // 36^6 vượt quá Integer.MAX_VALUE nên phải sinh bằng long
        String randomPart = Long.toString(RANDOM.nextLong(2_176_782_336L), 36).toUpperCase();
        return "ORD-" + LocalDate.now().toString().replace("-", "") + "-" + randomPart;
    }

    private static String truncate(String value, int maxLength) {
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private Long firstNonNull(Long primary, Long fallback) {
        return primary != null ? primary : fallback;
    }

    @Transactional(readOnly = true)
    public Map<Long, String> heldBoxStatesForLocker(Long lockerId) {
        if (lockerId == null) {
            return Map.of();
        }
        Map<Long, String> states = new HashMap<>();
        for (LockerOrder order : orderRepository.findHeldBoxOrdersByLockerId(lockerId)) {
            String status = order.getStatus() == null ? "" : order.getStatus().toUpperCase(Locale.ROOT);
            if ("EXPIRED".equals(status) && STORAGE_AWAITING_RETRIEVAL.equals(order.getStorageStage())) {
                Long boxId = order.getStorageRetrievalBoxId() != null
                        ? order.getStorageRetrievalBoxId()
                        : activeBoxId(order);
                if (boxId != null) {
                    states.put(boxId, "OCCUPIED");
                }
                continue;
            }
            if ("DRONE_DELIVERY".equalsIgnoreCase(order.getType()) && "CANCELED".equals(status)) {
                if (order.getSourceBoxId() != null) {
                    states.put(order.getSourceBoxId(), "OCCUPIED");
                }
                continue;
            }
            String boxStatus = ("STORING".equals(status) || "RETURNED".equals(status)) ? "OCCUPIED" : "RESERVED";
            for (Long boxId : allBoxIdsOf(order)) {
                // OCCUPIED thắng RESERVED nếu có trùng dữ liệu cũ.
                states.merge(boxId, boxStatus, (a, b) -> "OCCUPIED".equals(a) || "OCCUPIED".equals(b) ? "OCCUPIED" : b);
            }
        }
        return states;
    }

    public ActiveBoxOrderResponse getActiveOrderByBox(Long boxId) {
        List<LockerOrder> list = orderRepository.findActiveByBoxId(boxId);
        if (list.isEmpty()) {
            return null;
        }
        LockerOrder order = list.get(0);
        // Đơn thuê/giữ đồ không có người nhận: người lấy đồ là chủ đơn. KTV cần tên + SĐT để đối chiếu
        // với khách tại tủ (trước đây hiện "Khách: Khách ()").
        String name = order.getReceiverName();
        String phone = order.getReceiverPhone();
        if ((!StringUtils.hasText(name) || !StringUtils.hasText(phone)) && order.getUserId() != null) {
            try {
                UserSummary owner = userClient.getUser(order.getUserId()).data();
                if (owner != null) {
                    name = StringUtils.hasText(name) ? name : owner.fullName();
                    phone = StringUtils.hasText(phone) ? phone : owner.phoneNumber();
                }
            } catch (Exception ex) {
                log.warn("Could not load owner of order {} for box {}: {}", order.getId(), boxId, ex.getMessage());
            }
        }
        return new ActiveBoxOrderResponse(
                order.getId(),
                order.getOrderCode(),
                order.getUserId(),
                name,
                phone,
                order.getType(),
                order.getStatus(),
                order.getPinCode(),
                boxId
        );
    }

    @Transactional
    public OrderResponse relocateBox(Long orderId, Long newBoxId, Integer newBoxNumber) {
        return relocateBox(orderId, newBoxId, newBoxNumber, null);
    }

    @Transactional
    public OrderResponse relocateBox(Long orderId, Long newBoxId, Integer newBoxNumber, Long explicitOldBoxId) {
        LockerOrder order = find(orderId);
        Long oldBoxId = explicitOldBoxId != null ? explicitOldBoxId : activeBoxId(order);
        // Đổi mọi trường đang trỏ ô cũ: đơn gửi đã bỏ hàng có cả sendBoxId lẫn receiveBoxId là ô cũ — chỉ đổi
        // một trường thì lúc lấy hàng vẫn mở ô hỏng, và đơn vẫn bị tra ra là "đang nằm trong ô cũ".
        boolean moved = false;
        if (oldBoxId != null && oldBoxId.equals(order.getSendBoxId())) {
            order.setSendBoxId(newBoxId);
            moved = true;
        }
        if (oldBoxId != null && oldBoxId.equals(order.getReceiveBoxId())) {
            order.setReceiveBoxId(newBoxId);
            moved = true;
        }
        if (oldBoxId != null && oldBoxId.equals(order.getReservedBoxId())) {
            order.setReservedBoxId(newBoxId);
            moved = true;
        }
        if (oldBoxId != null && oldBoxId.equals(order.getSourceBoxId())) {
            order.setSourceBoxId(newBoxId);
            moved = true;
        }
        if (!moved) {
            Long fallbackOldBoxId = activeBoxId(order);
            if (fallbackOldBoxId != null && fallbackOldBoxId.equals(order.getSendBoxId())) {
                order.setSendBoxId(newBoxId);
                moved = true;
            }
            if (fallbackOldBoxId != null && fallbackOldBoxId.equals(order.getReceiveBoxId())) {
                order.setReceiveBoxId(newBoxId);
                moved = true;
            }
            if (fallbackOldBoxId != null && fallbackOldBoxId.equals(order.getReservedBoxId())) {
                order.setReservedBoxId(newBoxId);
                moved = true;
            }
        }
        if (!moved) {
            order.setReservedBoxId(newBoxId);
        }
        String previousPin = order.getPinCode();
        String newPin;
        do {
            newPin = generatePinCode();
        } while (newPin.equals(previousPin));
        order.setPinCode(newPin);
        order.setPinCodeIssuedAt(LocalDateTime.now());
        String boxLabel = newBoxNumber != null ? ("#" + newBoxNumber) : ("#" + newBoxId);
        addHistory(order.getId(), order.getStatus(), order.getStatus(), null,
                OrderDetailViews.NOTE_BOX_RELOCATED_PREFIX + boxLabel + OrderDetailViews.NOTE_BOX_RELOCATED_SUFFIX);
        closeBoxIncident(order, null, "KTV điều chuyển hàng sang ô " + boxLabel);
        LockerOrder saved = orderRepository.save(order);

        String where = lockerLabel(saved.getLockerId());
        String msg = "Đơn hàng " + saved.getOrderCode() + " tại " + where + " đã được KTV chuyển sang ô " + boxLabel + ". Mã mở tủ mới của bạn là: " + newPin;
        try {
            notificationClient.requestNotification(new NotificationRequest(
                    saved.getUserId(),
                    "Đơn hàng được chuyển sang ô mới",
                    msg,
                    "ORDER_RELOCATED",
                    saved.getId(),
                    "ORDER"
            ));
        } catch (Exception ex) {
            log.warn("Could not notify customer about relocated order {}: {}", saved.getId(), ex.getMessage());
        }

        Map<String, Object> payload = new HashMap<>();
        payload.put("orderId", saved.getId());
        payload.put("userId", saved.getUserId());
        payload.put("oldBoxId", oldBoxId);
        payload.put("newBoxId", newBoxId);
        payload.put("newBoxNumber", newBoxNumber);
        payload.put("pinCode", newPin);
        publish(DomainEventNames.ORDER_BOX_RELOCATED, saved, payload);

        return toResponse(saved);
    }

    @Transactional
    public OrderResponse directHandover(Long orderId, String otp) {
        LockerOrder order = find(orderId);
        assertHandoverVerified(order, otp);
        // Chốt phí ở mức lúc báo sự cố trước khi đơn hoàn tất (thời gian chờ KTV không tính).
        capOvertimeAtIncident(order);
        order.setBoxIncidentOpenedAt(null);
        order.setBoxIncidentBlocksAccess(false);
        order.setPinCode(null);
        addHistory(order.getId(), order.getStatus(), "COMPLETED", null,
                "KTV đã bàn giao hàng trực tiếp cho khách hàng tại Kiosk do sự cố");
        return transition(order, "COMPLETED", null, order.getReceiveBoxId(), "KTV bàn giao hàng trực tiếp cho khách tại Kiosk");
    }

    /// KTV trao hàng tận tay thay cho việc khách tự mở ô, nên phải chắc đó là người nhận: luôn đòi
    /// mã mở ô hiện hành của đơn (PIN 6 số, hoặc mã QR trong app) do khách đọc/đưa cho KTV.
    private void assertHandoverVerified(LockerOrder order, String otp) {
        if (!StringUtils.hasText(otp)) {
            throw new BusinessException(
                    "HANDOVER_OTP_REQUIRED", "Cần mã mở tủ của khách (PIN hoặc QR) để bàn giao trực tiếp.");
        }
        if (!StringUtils.hasText(order.getPinCode())) {
            throw new BusinessException(
                    "HANDOVER_OTP_UNAVAILABLE",
                    "Đơn không còn mã mở tủ hiệu lực nên không xác minh được người nhận.",
                    HttpStatus.CONFLICT);
        }
        String code = otp.trim();
        boolean matches = code.startsWith(QrTokenService.PREFIX)
                ? qrTokenService.matches(code, order.getId(), order.getPinCode())
                : MessageDigest.isEqual(
                        code.getBytes(StandardCharsets.UTF_8),
                        order.getPinCode().trim().getBytes(StandardCharsets.UTF_8));
        if (!matches) {
            throw new BusinessException("INVALID_OTP", "Mã xác nhận bàn giao không chính xác");
        }
    }

    @Transactional
    public OrderResponse hubEscrow(Long orderId, String sealNumber) {
        LockerOrder order = find(orderId);
        order.setPinCode(null);
        addHistory(order.getId(), order.getStatus(), order.getStatus(), null,
                "Hàng đã được niêm phong (Mã Seal: " + sealNumber + ") chuyển về Hub lưu trữ do Kiosk hết ô trống");
        LockerOrder saved = orderRepository.save(order);

        String msg = "Đơn hàng " + saved.getOrderCode() + " đã được niêm phong an toàn (Seal: " + sealNumber + ") chuyển về Hub. CSKH sẽ liên hệ hỗ trợ giao hàng tận nơi.";
        try {
            notificationClient.requestNotification(new NotificationRequest(
                    saved.getUserId(),
                    "Đơn hàng được niêm phong về Hub",
                    msg,
                    "ORDER_ESCROWED",
                    saved.getId(),
                    "ORDER"
            ));
        } catch (Exception ex) {
            log.warn("Could not notify customer about hub escrow order {}: {}", saved.getId(), ex.getMessage());
        }
        return toResponse(saved);
    }

    @Transactional
    public void addIncidentHistory(Long orderId, String note) {
        LockerOrder order = find(orderId);
        addHistory(order.getId(), order.getStatus(), order.getStatus(), null, note);
    }

    @Transactional
    public void updatePaymentStatus(Long orderId, String paymentStatus, String note, Long actorUserId) {
        LockerOrder order = find(orderId);
        boolean refunded = "REFUNDED".equalsIgnoreCase(paymentStatus)
                && !"REFUNDED".equalsIgnoreCase(order.getPaymentStatus());
        order.setPaymentStatus(paymentStatus);
        orderRepository.save(order);
        if (refunded) {
            // Tiền đã hoàn cho khách ⇒ trả lượt mã giảm giá + hoàn điểm đã dùng (idempotent).
            benefits.releaseBenefits(order);
        }
        if (StringUtils.hasText(note)) {
            addHistory(order.getId(), order.getStatus(), order.getStatus(), actorUserId, note);
        }
    }
}
