package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.order.client.LockerCellClient;
import com.huynqb.laundrylocker.order.client.LockerClient;
import com.huynqb.laundrylocker.order.client.LockerLookupClient;
import com.huynqb.laundrylocker.order.client.NotificationClient;
import com.huynqb.laundrylocker.order.client.UserClient;
import com.huynqb.laundrylocker.order.dto.OrderRatingRequest;
import com.huynqb.laundrylocker.order.dto.OrderRatingResponse;
import com.huynqb.laundrylocker.order.model.LockerOrder;
import com.huynqb.laundrylocker.order.model.OrderRating;
import com.huynqb.laundrylocker.order.repository.*;
import com.huynqb.laundrylocker.order.settings.TestOrderRules;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/// Khách xem lại câu trả lời của Lock.R ngay dưới đánh giá trong trang đơn (F3-G22).
@ExtendWith(MockitoExtension.class)
class OrderServiceRatingReplyTest {

    private static final LocalDateTime REPLIED_AT = LocalDateTime.of(2026, 12, 7, 11, 34, 36);

    @Mock private LockerOrderRepository orderRepository;
    @Mock private OrderDetailRepository detailRepository;
    @Mock private OrderStatusHistoryRepository historyRepository;
    @Mock private OrderRatingRepository ratingRepository;
    @Mock private OrderComplaintRepository complaintRepository;
    @Mock private PromotionRepository promotionRepository;
    @Mock private PromotionUsageRepository promotionUsageRepository;
    @Mock private PromotionClaimRepository promotionClaimRepository;
    @Mock private RabbitTemplate rabbitTemplate;
    @Mock private UserClient userClient;
    @Mock private LockerClient lockerClient;
    @Mock private LockerCellClient lockerCellClient;
    @Mock private LockerLookupClient lockerLookupClient;
    @Mock private NotificationClient notificationClient;
    @Mock private QrTokenService qrTokenService;
    @Mock private OrderBenefitService benefits;
    @Mock private PromotionViews promotionViews;
    @Mock private PaidOrderEffects paidEffects;

    private OrderService orderService;

    @BeforeEach
    void setUp() {
        orderService = new OrderService(
                orderRepository,
                detailRepository,
                historyRepository,
                ratingRepository,
                complaintRepository,
                promotionRepository,
                promotionUsageRepository,
                promotionClaimRepository,
                rabbitTemplate,
                userClient,
                lockerClient,
                lockerCellClient,
                lockerLookupClient,
                notificationClient,
                qrTokenService,
                TestOrderRules.defaults(), benefits, promotionViews, paidEffects);
    }

    @Test
    void orderRatingCarriesTheAdminReply() {
        when(ratingRepository.findByOrderId(261L)).thenReturn(Optional.of(rating(4, "cảm ơn bạn", REPLIED_AT)));

        OrderRatingResponse response = orderService.rating(261L);

        assertEquals(4, response.rating());
        assertEquals("cảm ơn bạn", response.adminReply());
        assertEquals(REPLIED_AT, response.repliedAt());
    }

    @Test
    void ratingWithoutReplyHasNoReplyFields() {
        when(ratingRepository.findByOrderId(261L)).thenReturn(Optional.of(rating(5, null, null)));

        OrderRatingResponse response = orderService.rating(261L);

        assertNull(response.adminReply());
        assertNull(response.repliedAt());
    }

    @Test
    void myRatingsCarryTheAdminReply() {
        when(ratingRepository.findByUserIdOrderByCreatedAtDesc(30L))
                .thenReturn(List.of(rating(4, "cảm ơn bạn", REPLIED_AT)));

        List<OrderRatingResponse> responses = orderService.myRatings(30L);

        assertEquals("cảm ơn bạn", responses.get(0).adminReply());
        assertEquals(REPLIED_AT, responses.get(0).repliedAt());
    }

    @Test
    void editingTheRatingKeepsTheEarlierReply() {
        LockerOrder order = new LockerOrder();
        order.setId(261L);
        order.setUserId(30L);
        order.setStatus("COMPLETED");
        when(orderRepository.findById(261L)).thenReturn(Optional.of(order));
        when(ratingRepository.findByOrderId(261L)).thenReturn(Optional.of(rating(4, "cảm ơn bạn", REPLIED_AT)));
        when(ratingRepository.save(any(OrderRating.class))).thenAnswer(i -> i.getArgument(0));

        OrderRatingResponse response = orderService.rate(261L, new OrderRatingRequest(5, "Tốt"), 30L);

        assertEquals(5, response.rating());
        assertEquals("Tốt", response.comment());
        assertEquals("cảm ơn bạn", response.adminReply());
        assertEquals(REPLIED_AT, response.repliedAt());
    }

    private static OrderRating rating(int stars, String reply, LocalDateTime repliedAt) {
        OrderRating rating = new OrderRating();
        rating.setId(10L);
        rating.setOrderId(261L);
        rating.setUserId(30L);
        rating.setRating(stars);
        rating.setComment("Ổn, quần áo vẫn được nguyên vẹn");
        rating.setAdminReply(reply);
        rating.setRepliedAt(repliedAt);
        return rating;
    }
}
