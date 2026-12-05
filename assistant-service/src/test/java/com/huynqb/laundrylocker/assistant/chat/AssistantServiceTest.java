package com.huynqb.laundrylocker.assistant.chat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.huynqb.laundrylocker.assistant.chat.ChatDtos.AskRequest;
import com.huynqb.laundrylocker.assistant.chat.ChatDtos.AskResponse;
import com.huynqb.laundrylocker.assistant.chat.ChatDtos.SourceView;
import com.huynqb.laundrylocker.assistant.chat.ConversationRepository.ConversationRow;
import com.huynqb.laundrylocker.assistant.chat.ConversationRepository.MessageRow;
import com.huynqb.laundrylocker.assistant.data.LiveDataService;
import com.huynqb.laundrylocker.assistant.knowledge.ChunkRepository;
import com.huynqb.laundrylocker.assistant.knowledge.RetrievedChunk;
import com.huynqb.laundrylocker.assistant.orders.OrderContextService;
import com.huynqb.laundrylocker.assistant.provider.AnswerGenerator;
import com.huynqb.laundrylocker.assistant.provider.AnswerGenerator.ChatTurn;
import com.huynqb.laundrylocker.assistant.provider.AnswerGenerator.Citation;
import com.huynqb.laundrylocker.assistant.provider.AnswerGenerator.ContextDocument;
import com.huynqb.laundrylocker.assistant.provider.AnswerGenerator.GeneratedAnswer;
import com.huynqb.laundrylocker.assistant.provider.AnswerGenerator.LiveData;
import com.huynqb.laundrylocker.assistant.provider.AnswerGenerator.ToolOutput;
import com.huynqb.laundrylocker.assistant.provider.AnswerGenerator.ToolSpec;
import com.huynqb.laundrylocker.assistant.provider.AnswerGenerator.Request;
import com.huynqb.laundrylocker.assistant.provider.DiacriticsRestorer;
import com.huynqb.laundrylocker.assistant.provider.EmbeddingProvider;
import com.huynqb.laundrylocker.assistant.query.QuestionPreparer;
import com.huynqb.laundrylocker.assistant.settings.AssistantRules;
import com.huynqb.laundrylocker.assistant.settings.AssistantSettingsCatalog;
import com.huynqb.laundrylocker.common.settings.BusinessSettings;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/// Các nhánh của `ask`: có/không dữ liệu đơn, order-service lỗi, câu gõ không dấu.
class AssistantServiceTest {

    private static final long USER = 42L;
    private static final ContextDocument ORDERS = new ContextDocument(
            "Đơn hàng của bạn", "Dữ liệu lúc 14:05 13/10/2026 (giờ Việt Nam)", "1. Mã đơn ORD-20261012-AB12 …");
    private static final RetrievedChunk GUIDE = new RetrievedChunk(
            11, 1, "Hướng dẫn sử dụng Lock.R cho khách hàng", 0, "Gửi hàng", "Mở ứng dụng, chọn Gửi hàng.", 0.8);

    private final ConversationRepository conversations = mock(ConversationRepository.class);
    private final ChunkRepository chunks = mock(ChunkRepository.class);
    private final EmbeddingProvider embeddings = mock(EmbeddingProvider.class);
    private final AnswerGenerator generator = mock(AnswerGenerator.class);
    private final DiacriticsRestorer restorer = mock(DiacriticsRestorer.class);
    private final OrderContextService orderContext = mock(OrderContextService.class);
    private final LiveDataService liveData = mock(LiveDataService.class);
    private final Map<String, Object> settings = new HashMap<>();

    @BeforeEach
    void setUp() {
        when(embeddings.configured()).thenReturn(true);
        when(embeddings.embed(anyList(), any())).thenReturn(List.of(new float[1024]));
        when(generator.configured()).thenReturn(true);
        when(generator.model()).thenReturn("claude-haiku-4-5");
        when(restorer.configured()).thenReturn(true);
        when(conversations.countQuestionsSince(anyLong(), any())).thenReturn(0L);
        when(conversations.create(anyLong(), anyString())).thenReturn(5L);
        when(conversations.addMessage(anyLong(), anyString(), anyString(), any(), anyBoolean(), any(), any(), any(), any()))
                .thenReturn(100L);
    }

    @Test
    void orderQuestionWithoutMatchingDocumentsStillAsksTheModelWithTheOrderData() {
        when(chunks.search(any(), any(), anyInt())).thenReturn(List.of());
        when(orderContext.load(eq(USER), anyString())).thenReturn(Optional.of(ORDERS));
        when(generator.generate(any(Request.class))).thenReturn(new GeneratedAnswer(
                "Đơn ORD-20261012-AB12 đang nằm trong ô, chưa có người lấy.", false,
                List.of(new Citation(0, "Trạng thái: Hàng đang nằm trong ô")), 500, 40));

        AskResponse response = service().ask(USER, List.of("CUSTOMER"),
                new AskRequest(null, "Đơn gửi hàng hôm qua của tôi đã có người lấy chưa?"));

        assertFalse(response.refused());
        assertEquals("Đơn ORD-20261012-AB12 đang nằm trong ô, chưa có người lấy.", response.answer());
        Request sent = sent();
        assertEquals("Đơn gửi hàng hôm qua của tôi đã có người lấy chưa?", sent.question());
        assertEquals(List.of(), sent.chunks());
        assertEquals(List.of(), sent.history());
        assertEquals(ORDERS, sent.extra());
        assertEquals("CUSTOMER", sent.role());
        // Nguồn "Đơn hàng của bạn" không có id tài liệu và không kèm bản sao dữ liệu đơn.
        assertEquals(List.of(new SourceView(0, "Đơn hàng của bạn", 0, ORDERS.context(), "")), response.sources());
        ArgumentCaptor<String> citations = ArgumentCaptor.forClass(String.class);
        verify(conversations).addMessage(eq(5L), eq(ConversationRepository.ASSISTANT), anyString(),
                citations.capture(), eq(false), any(), eq("claude-haiku-4-5"), eq(500L), eq(40L));
        assertFalse(citations.getValue().contains("ORD-20261012-AB12"));
    }

    @Test
    void orderServiceFailureWithoutDocumentsRefusesWithoutCallingTheModel() {
        when(chunks.search(any(), any(), anyInt())).thenReturn(List.of());
        when(orderContext.load(anyLong(), anyString())).thenReturn(Optional.empty());

        AskResponse response = service().ask(USER, List.of("CUSTOMER"), new AskRequest(null, "Đơn hàng của tôi đâu?"));

        assertTrue(response.refused());
        assertEquals(AssistantService.NO_ANSWER_TEXT, response.answer());
        verify(generator, never()).generate(any(Request.class));
    }

    @Test
    void orderServiceFailureWithDocumentsAnswersFromDocumentsOnly() {
        when(chunks.search(any(), any(), anyInt())).thenReturn(List.of(GUIDE));
        when(orderContext.load(anyLong(), anyString())).thenReturn(Optional.empty());
        when(generator.generate(any(Request.class)))
                .thenReturn(new GeneratedAnswer("Mở ứng dụng.", false, List.of(new Citation(0, "Mở ứng dụng")), 1, 1));

        AskResponse response = service().ask(USER, List.of("CUSTOMER"), new AskRequest(null, "Đơn hàng của tôi đâu?"));

        assertFalse(response.refused());
        assertEquals(List.of(GUIDE), sent().chunks());
        assertNull(sent().extra());
        assertEquals(1L, response.sources().get(0).documentId());
    }

    @Test
    void generalQuestionNeverLoadsOrders() {
        when(chunks.search(any(), any(), anyInt())).thenReturn(List.of(GUIDE));
        when(generator.generate(any(Request.class)))
                .thenReturn(new GeneratedAnswer("Mở ứng dụng.", false, List.of(), 1, 1));

        service().ask(USER, List.of("CUSTOMER"), new AskRequest(null, "Làm sao để gửi hàng?"));

        verifyNoInteractions(orderContext);
        assertNull(sent().extra());
    }

    @Test
    void orderContextSettingOffNeverLoadsOrders() {
        settings.put(AssistantSettingsCatalog.ORDER_CONTEXT_ENABLED, false);
        when(chunks.search(any(), any(), anyInt())).thenReturn(List.of());

        AskResponse response = service().ask(USER, List.of("CUSTOMER"), new AskRequest(null, "Đơn hàng của tôi đâu?"));

        assertTrue(response.refused());
        verifyNoInteractions(orderContext);
    }

    /// "Còn hạn lấy thì sao?" không tự nói về đơn, nhưng câu trước trong hội thoại thì có.
    @Test
    void followUpToAnOrderQuestionKeepsTheOrderData() {
        when(conversations.find(9L)).thenReturn(Optional.of(new ConversationRow(
                9L, USER, "Đơn của tôi", LocalDateTime.now(), LocalDateTime.now(), 2)));
        when(conversations.lastMessages(9L, 6)).thenReturn(List.of(
                new MessageRow(1, 9, ConversationRepository.USER, "Đơn ORD-20261012-AB12 thanh toán chưa?", null,
                        false, null, null, LocalDateTime.now()),
                new MessageRow(2, 9, ConversationRepository.ASSISTANT, "Đã thanh toán.", null, false, 0.1, null,
                        LocalDateTime.now())));
        when(chunks.search(any(), any(), anyInt())).thenReturn(List.of());
        when(orderContext.load(eq(USER), anyString())).thenReturn(Optional.of(ORDERS));
        when(generator.generate(any(Request.class)))
                .thenReturn(new GeneratedAnswer("Hạn lấy là 16:12 14/10.", false, List.of(), 1, 1));

        AskResponse response = service().ask(USER, List.of("CUSTOMER"), new AskRequest(9L, "Còn hạn lấy thì sao?"));

        assertFalse(response.refused());
        ArgumentCaptor<String> codeSource = ArgumentCaptor.forClass(String.class);
        verify(orderContext).load(eq(USER), codeSource.capture());
        assertTrue(codeSource.getValue().contains("ORD-20261012-AB12"), "earlier order code is kept in focus");
        Request sent = sent();
        assertEquals("Còn hạn lấy thì sao?", sent.question());
        assertEquals(List.of(new ChatTurn(true, "Đơn ORD-20261012-AB12 thanh toán chưa?"),
                new ChatTurn(false, "Đã thanh toán.")), sent.history());
        assertEquals(ORDERS, sent.extra());
    }

    @Test
    void unaccentedQuestionIsRestoredForRetrievalAndTheModelButStoredAsTyped() {
        String typed = "lam sao de gui hang cho nguoi khac qua tu?";
        String restored = "Làm sao để gửi hàng cho người khác qua tủ?";
        when(restorer.restore(typed)).thenReturn(restored);
        when(chunks.search(any(), any(), anyInt())).thenReturn(List.of(GUIDE));
        when(generator.generate(any(Request.class)))
                .thenReturn(new GeneratedAnswer("Mở ứng dụng.", false, List.of(), 1, 1));

        service().ask(USER, List.of("CUSTOMER"), new AskRequest(null, typed));

        verify(embeddings).embed(List.of(restored), EmbeddingProvider.InputType.QUERY);
        assertEquals(restored, sent().question());
        assertNull(sent().extra());
        verify(conversations).create(USER, typed);
        verify(conversations).addMessage(5L, ConversationRepository.USER, typed, null, false, null, null, null, null);
    }

    @Test
    void unaccentedOrderQuestionIsDetectedAfterRestoration() {
        String typed = "tu toi thue con bao lau het gio";
        when(restorer.restore(typed)).thenReturn("Tủ tôi thuê còn bao lâu hết giờ");
        when(chunks.search(any(), any(), anyInt())).thenReturn(List.of());
        when(orderContext.load(eq(USER), anyString())).thenReturn(Optional.of(ORDERS));
        when(generator.generate(any(Request.class)))
                .thenReturn(new GeneratedAnswer("Còn 2 giờ.", false, List.of(), 1, 1));

        AskResponse response = service().ask(USER, List.of("CUSTOMER"), new AskRequest(null, typed));

        assertFalse(response.refused());
        assertEquals("Tủ tôi thuê còn bao lâu hết giờ", sent().question());
        assertEquals(ORDERS, sent().extra());
    }

    @Test
    void restorationFailureUsesTheTypedQuestion() {
        String typed = "lam sao de gui hang cho nguoi khac qua tu?";
        when(restorer.restore(typed)).thenThrow(new RuntimeException("timeout"));
        when(chunks.search(any(), any(), anyInt())).thenReturn(List.of(GUIDE));
        when(generator.generate(any(Request.class)))
                .thenReturn(new GeneratedAnswer("Mở ứng dụng.", false, List.of(), 1, 1));

        service().ask(USER, List.of("CUSTOMER"), new AskRequest(null, typed));

        verify(embeddings).embed(List.of(typed), EmbeddingProvider.InputType.QUERY);
        assertEquals(typed, sent().question());
        assertNull(sent().extra());
    }

    @Test
    void citationIndexPastTheChunksMapsToTheOrderSourceOnlyWhenOrdersWereSent() {
        GeneratedAnswer answer = new GeneratedAnswer("x", false,
                List.of(new Citation(0, "Mở ứng dụng"), new Citation(1, "Trạng thái"), new Citation(1, "Thanh toán")),
                1, 1);

        List<SourceView> withOrders = AssistantService.sources(answer, List.of(GUIDE), ORDERS);
        List<SourceView> withoutOrders = AssistantService.sources(answer, List.of(GUIDE), null);

        assertEquals(2, withOrders.size());
        assertEquals("Đơn hàng của bạn", withOrders.get(1).documentTitle());
        assertEquals(0, withOrders.get(1).documentId());
        assertEquals(1, withoutOrders.size());
    }

    // ── Vai trò đang dùng và dữ liệu hệ thống (F4-G12) ───────────────────────────────────────────

    private static final LiveData KTV_TOOLS = new LiveData() {
        @Override
        public List<ToolSpec> tools() {
            return List.of(new ToolSpec("ktv_reports", "Phiếu sự cố tủ", "Phiếu.", Map.of(), List.of()));
        }

        @Override
        public ToolOutput call(String name, Map<String, Object> input) {
            return ToolOutput.ok("[]");
        }

        @Override
        public int maxRounds() {
            return 3;
        }
    };

    @Test
    void chosenTechnicianRoleReadsTechnicianDocumentsAndNeverCustomerOrders() {
        when(chunks.search(any(), any(), anyInt())).thenReturn(List.of());
        when(liveData.forAsker(USER, 7L, "LOCKER_TECHNICIAN")).thenReturn(Optional.of(KTV_TOOLS));
        when(generator.generate(any(Request.class))).thenReturn(new GeneratedAnswer(
                "Bạn đang giữ 2 phiếu.", false, List.of(), 400, 35, List.of("Phiếu sự cố tủ")));

        AskResponse response = service().ask(USER, 7L, List.of("CUSTOMER", "LOCKER_TECHNICIAN"),
                new AskRequest(null, "Đơn của tôi hôm nay có mấy phiếu?", "LOCKER_TECHNICIAN"), false);

        verify(chunks).search(any(), eq(List.of("ALL", "LOCKER_TECHNICIAN")), anyInt());
        verifyNoInteractions(orderContext);
        Request sent = sent();
        assertEquals("LOCKER_TECHNICIAN", sent.role());
        assertSame(KTV_TOOLS, sent.liveData());
        assertFalse(response.refused(), "tools let the model answer even without matching documents");
        assertEquals(List.of(new SourceView(0, "Phiếu sự cố tủ", 0,
                "Dữ liệu hệ thống lúc 14:05 13/10/2026 (giờ Việt Nam)", "")), response.sources());
    }

    @Test
    void roleTheAccountDoesNotHaveFallsBackToCustomer() {
        when(chunks.search(any(), any(), anyInt())).thenReturn(List.of(GUIDE));
        when(generator.generate(any(Request.class)))
                .thenReturn(new GeneratedAnswer("Mở ứng dụng.", false, List.of(), 1, 1));

        service().ask(USER, null, List.of("CUSTOMER"), new AskRequest(null, "Làm sao để gửi hàng?", "ADMIN"), false);

        verify(chunks).search(any(), eq(List.of("ALL", "CUSTOMER")), anyInt());
        verify(liveData).forAsker(USER, null, "CUSTOMER");
        assertEquals("CUSTOMER", sent().role());
    }

    @Test
    void chosenAdminRoleReadsEveryDocument() {
        when(chunks.search(any(), any(), anyInt())).thenReturn(List.of(GUIDE));
        when(generator.generate(any(Request.class)))
                .thenReturn(new GeneratedAnswer("Mở ứng dụng.", false, List.of(), 1, 1));

        service().ask(USER, null, List.of("ADMIN"), new AskRequest(null, "Hôm nay có bao nhiêu đơn?", "ADMIN"), false);

        verify(chunks).search(any(), isNull(), anyInt());
        assertEquals("ADMIN", sent().role());
    }

    @Test
    void liveDataSettingOffNeverOffersTools() {
        settings.put(AssistantSettingsCatalog.LIVE_DATA_ENABLED, false);
        when(chunks.search(any(), any(), anyInt())).thenReturn(List.of());

        AskResponse response = service().ask(USER, null, List.of("LOCKER_TECHNICIAN"),
                new AskRequest(null, "Tôi đang giữ mấy phiếu?", "LOCKER_TECHNICIAN"), false);

        assertTrue(response.refused());
        verifyNoInteractions(liveData);
        verify(generator, never()).generate(any(Request.class));
    }

    @Test
    void dataSourcesDoNotDuplicateThePreloadedOrderSource() {
        when(chunks.search(any(), any(), anyInt())).thenReturn(List.of());
        when(orderContext.load(eq(USER), anyString())).thenReturn(Optional.of(ORDERS));
        when(generator.generate(any(Request.class))).thenReturn(new GeneratedAnswer("Đơn đã xong.", false,
                List.of(new Citation(0, "Trạng thái")), 1, 1, List.of("Đơn hàng của bạn", "Hoàn tiền của bạn")));

        AskResponse response = service().ask(USER, List.of("CUSTOMER"), new AskRequest(null, "Đơn của tôi xong chưa?"));

        assertEquals(List.of("Đơn hàng của bạn", "Hoàn tiền của bạn"),
                response.sources().stream().map(SourceView::documentTitle).toList());
    }

    @Test
    void recentConversationsExposeLastAssistantReply() {
        when(conversations.listRecent(eq(USER), eq(20), eq(0))).thenReturn(List.of(
                new ConversationRow(
                        15L, USER, "Phí gia hạn là bao nhiêu?",
                        LocalDateTime.now(), LocalDateTime.now(), 2,
                        "Phí gia hạn là 1.000đ mỗi giờ.", false)));

        List<ChatDtos.ConversationView> list = service().recentConversations(USER, 0, 20);

        assertEquals(1, list.size());
        assertEquals("Phí gia hạn là 1.000đ mỗi giờ.", list.get(0).lastAnswer());
        assertFalse(list.get(0).lastAnswerRefused());
    }

    /// Câu hỏi đã gửi mô hình (đúng một lần).
    private Request sent() {
        ArgumentCaptor<Request> request = ArgumentCaptor.forClass(Request.class);
        verify(generator).generate(request.capture());
        return request.getValue();
    }

    private AssistantService service() {
        AssistantRules rules = new AssistantRules(
                BusinessSettings.inMemory("assistant", new AssistantSettingsCatalog(), settings));
        return new AssistantService(conversations, chunks, embeddings, generator, rules,
                new QuestionPreparer(restorer, rules), orderContext, liveData, new ObjectMapper(),
                Clock.fixed(Instant.parse("2026-10-13T07:05:00Z"), ZoneOffset.UTC));
    }
}
