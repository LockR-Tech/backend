package com.huynqb.laundrylocker.locker.service;

import com.huynqb.laundrylocker.common.audit.ActionLog;
import com.huynqb.laundrylocker.common.audit.RequestActor;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.common.exception.NotFoundException;
import com.huynqb.laundrylocker.common.media.CloudinaryMediaStorage;
import com.huynqb.laundrylocker.common.media.MediaPurpose;
import com.huynqb.laundrylocker.common.media.VerifiedMedia;
import com.huynqb.laundrylocker.locker.dto.ReportAttachmentRequest;
import com.huynqb.laundrylocker.locker.dto.ReportAttachmentResponse;
import com.huynqb.laundrylocker.locker.model.AttachmentStage;
import com.huynqb.laundrylocker.locker.model.LockerReport;
import com.huynqb.laundrylocker.locker.model.RepairLog;
import com.huynqb.laundrylocker.locker.model.ReportAttachment;
import com.huynqb.laundrylocker.locker.repository.LockerReportRepository;
import com.huynqb.laundrylocker.locker.repository.RepairLogRepository;
import com.huynqb.laundrylocker.locker.repository.ReportAttachmentRepository;
import com.huynqb.laundrylocker.locker.settings.LockerRules;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/// Ảnh hiện trường / xác nhận / quá trình / nghiệm thu của phiếu sự cố (ADR-0004).
@Service
@RequiredArgsConstructor
public class ReportAttachmentService {

    private final ReportAttachmentRepository attachmentRepository;
    private final LockerReportRepository reportRepository;
    private final RepairLogRepository repairLogRepository;
    private final CloudinaryMediaStorage mediaStorage;
    /// Giới hạn số ảnh mỗi lần gửi / mỗi phiếu do admin cấu hình (ADR-0005).
    private final LockerRules rules;

    @Autowired(required = false)
    private ObjectProvider<ActionLog> actionLog;

    private void audit(ActionLog.Entry entry, Long actorUserId, boolean admin) {
        ActionLog logger = actionLog == null ? null : actionLog.getIfAvailable();
        if (logger == null || entry == null) {
            return;
        }
        RequestActor actor = RequestActor.current();
        if (actor == null && actorUserId != null) {
            actor = new RequestActor(actorUserId, admin ? "ADMIN" : null);
        }
        logger.record(entry, actor);
    }

    // ---- Dùng bên trong transaction của LockerService ----

    /// Xác minh + lưu ảnh cho một phiếu. Không kiểm quyền — người gọi tự kiểm.
    List<ReportAttachmentResponse> attach(
            LockerReport report,
            AttachmentStage stage,
            List<ReportAttachmentRequest> requests,
            Long actorUserId,
            Long repairLogId,
            int perRequestLimit) {
        if (requests == null || requests.isEmpty()) {
            return List.of();
        }
        if (requests.size() > perRequestLimit) {
            throw limitExceeded("At most " + perRequestLimit + " images per request");
        }
        int maxPerReport = rules.reportPhotosTotal();
        long total = attachmentRepository.countByReportId(report.getId());
        if (total + requests.size() > maxPerReport) {
            throw limitExceeded("A report can hold at most " + maxPerReport + " images");
        }
        int maxReporterPerReport = rules.reportPhotosReporterTotal();
        if (stage == AttachmentStage.REPORT
                && attachmentRepository.countByReportIdAndStage(report.getId(), stage) + requests.size()
                        > maxReporterPerReport) {
            throw limitExceeded("A report can hold at most " + maxReporterPerReport + " reporter images");
        }
        Set<String> seen = new HashSet<>();
        List<ReportAttachment> entities = new ArrayList<>(requests.size());
        for (ReportAttachmentRequest request : requests) {
            if (request == null) {
                continue;
            }
            VerifiedMedia media = mediaStorage.verify(request.media(), MediaPurpose.REPORT_EVIDENCE, actorUserId);
            if (!seen.add(media.publicId()) || attachmentRepository.existsByPublicId(media.publicId())) {
                throw new BusinessException(
                        "ATTACHMENT_DUPLICATE", "Image is already attached: " + media.publicId(), HttpStatus.CONFLICT);
            }
            ReportAttachment attachment = new ReportAttachment();
            attachment.setReportId(report.getId());
            attachment.setRepairLogId(repairLogId);
            attachment.setStage(stage);
            attachment.setPublicId(media.publicId());
            attachment.setSecureUrl(media.secureUrl());
            attachment.setFormat(media.format());
            attachment.setBytes(media.bytes());
            attachment.setWidth(media.width());
            attachment.setHeight(media.height());
            attachment.setCaption(StringUtils.hasText(request.caption()) ? request.caption().trim() : null);
            attachment.setLatitude(request.latitude());
            attachment.setLongitude(request.longitude());
            attachment.setCapturedAt(parseCapturedAt(request.capturedAt()));
            attachment.setUploadedByUserId(actorUserId);
            entities.add(attachment);
        }
        return attachmentRepository.saveAll(entities).stream().map(this::toResponse).toList();
    }

    /// Sao chép ảnh minh chứng chụp trong ca kiểm tra định kỳ (đã upload lên Cloudinary)
    /// sang danh sách ảnh hiện trường (stage REPORT) của phiếu sự cố vừa tự động tạo.
    List<ReportAttachmentResponse> attachFromInspectionUrls(
            LockerReport report, List<String> photoUrls, Long actorUserId) {
        if (report == null || report.getId() == null || photoUrls == null || photoUrls.isEmpty()) {
            return List.of();
        }
        int maxTotal = rules.reportPhotosTotal();
        int maxReporter = rules.reportPhotosReporterTotal();
        long currentTotal = attachmentRepository.countByReportId(report.getId());
        long currentReporter = attachmentRepository.countByReportIdAndStage(report.getId(), AttachmentStage.REPORT);
        long remaining = Math.min(maxTotal - currentTotal, maxReporter - currentReporter);
        if (remaining <= 0) {
            return List.of();
        }
        Set<String> seen = new HashSet<>();
        List<ReportAttachment> entities = new ArrayList<>();
        int index = 0;
        for (String rawUrl : photoUrls) {
            if (entities.size() >= remaining) {
                break;
            }
            if (!StringUtils.hasText(rawUrl)) {
                continue;
            }
            String url = rawUrl.trim();
            if (!url.startsWith("http://") && !url.startsWith("https://")) {
                continue;
            }
            String publicId = deriveInspectionPublicId(report.getId(), url, index++);
            if (!seen.add(publicId) || attachmentRepository.existsByPublicId(publicId)) {
                continue;
            }
            ReportAttachment attachment = new ReportAttachment();
            attachment.setReportId(report.getId());
            attachment.setStage(AttachmentStage.REPORT);
            attachment.setPublicId(publicId);
            attachment.setSecureUrl(url);
            attachment.setFormat(extractUrlExtension(url));
            attachment.setCaption("Ảnh minh chứng kiểm tra định kỳ");
            attachment.setUploadedByUserId(actorUserId != null ? actorUserId : 0L);
            entities.add(attachment);
        }
        if (entities.isEmpty()) {
            return List.of();
        }
        return attachmentRepository.saveAll(entities).stream().map(this::toResponse).toList();
    }

    private static String deriveInspectionPublicId(Long reportId, String url, int index) {
        String clean = url;
        int queryIdx = clean.indexOf('?');
        if (queryIdx > 0) {
            clean = clean.substring(0, queryIdx);
        }
        int uploadIdx = clean.indexOf("/upload/");
        if (uploadIdx > 0) {
            String path = clean.substring(uploadIdx + "/upload/".length());
            if (path.matches("^v\\d+/.*")) {
                int slash = path.indexOf('/');
                if (slash > 0) {
                    path = path.substring(slash + 1);
                }
            }
            int dot = path.lastIndexOf('.');
            if (dot > 0) {
                path = path.substring(0, dot);
            }
            if (StringUtils.hasText(path) && path.length() <= 255) {
                return path;
            }
        }
        String fallback = "inspection/rpt-" + reportId + "/" + index + "-" + Integer.toHexString(url.hashCode());
        return fallback.length() <= 255 ? fallback : fallback.substring(0, 255);
    }

    private static String extractUrlExtension(String url) {
        String clean = url;
        int queryIdx = clean.indexOf('?');
        if (queryIdx > 0) {
            clean = clean.substring(0, queryIdx);
        }
        int dot = clean.lastIndexOf('.');
        int slash = clean.lastIndexOf('/');
        if (dot > slash && dot > 0 && dot < clean.length() - 1) {
            String ext = clean.substring(dot + 1).toLowerCase(Locale.ROOT);
            if (ext.length() <= 10 && ext.matches("[a-z0-9]+")) {
                return ext;
            }
        }
        return null;
    }

    /// KTV chỉ gắn ảnh vào phiếu mình đang xử lý; ADMIN gắn được mọi lúc.
    void assertCanAttachAsStaff(LockerReport report, Long actorUserId, boolean admin) {
        if (admin) {
            return;
        }
        if (!"IN_PROGRESS".equalsIgnoreCase(report.getStatus())) {
            throw new BusinessException(
                    "REPORT_NOT_IN_PROGRESS", "Photos can only be added while the report is in progress");
        }
        if (actorUserId == null || !actorUserId.equals(report.getAssignedToUserId())) {
            throw new BusinessException(
                    "REPORT_NOT_ASSIGNED", "Only the assigned technician can add photos", HttpStatus.FORBIDDEN);
        }
    }

    boolean hasStage(Long reportId, AttachmentStage stage) {
        return attachmentRepository.countByReportIdAndStage(reportId, stage) > 0;
    }

    Map<Long, List<ReportAttachmentResponse>> byReportIds(Collection<Long> reportIds) {
        if (reportIds == null || reportIds.isEmpty()) {
            return Map.of();
        }
        return attachmentRepository.findByReportIdInOrderByCreatedAtAscIdAsc(reportIds).stream()
                .map(this::toResponse)
                .collect(Collectors.groupingBy(ReportAttachmentResponse::reportId));
    }

    Map<Long, List<ReportAttachmentResponse>> byRepairLogIds(Collection<Long> repairLogIds) {
        if (repairLogIds == null || repairLogIds.isEmpty()) {
            return Map.of();
        }
        return attachmentRepository.findByRepairLogIdInOrderByCreatedAtAscIdAsc(repairLogIds).stream()
                .map(this::toResponse)
                .collect(Collectors.groupingBy(ReportAttachmentResponse::repairLogId));
    }

    // ---- API công khai ----

    @Transactional(readOnly = true)
    public List<ReportAttachmentResponse> list(Long reportId, String stage) {
        findReport(reportId);
        List<ReportAttachment> attachments = StringUtils.hasText(stage)
                ? attachmentRepository.findByReportIdAndStageOrderByCreatedAtAscIdAsc(reportId, parseStage(stage))
                : attachmentRepository.findByReportIdOrderByCreatedAtAscIdAsc(reportId);
        return attachments.stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<ReportAttachmentResponse> listForReporter(Long reportId, Long userId) {
        assertReporter(findReport(reportId), userId);
        return list(reportId, null);
    }

    /// Người báo bổ sung ảnh hiện trường khi phiếu chưa được đóng.
    @Transactional
    public List<ReportAttachmentResponse> addByReporter(Long reportId, Long userId, List<ReportAttachmentRequest> requests) {
        LockerReport report = findReport(reportId);
        assertReporter(report, userId);
        if (isClosedReport(report.getStatus())) {
            throw new BusinessException("REPORT_ALREADY_RESOLVED", "Phiếu đã được đóng", HttpStatus.CONFLICT);
        }
        return attach(report, AttachmentStage.REPORT, requests, userId, null, rules.reportPhotosPerRequestReporter());
    }

    /// KTV (người được giao) hoặc ADMIN thêm ảnh xác nhận / quá trình / nghiệm thu.
    /// `note` có giá trị ⇒ tạo một dòng nhật ký và gắn ảnh vào dòng đó.
    @Transactional
    public List<ReportAttachmentResponse> addByStaff(
            Long reportId,
            String stage,
            String note,
            List<ReportAttachmentRequest> requests,
            Long actorUserId,
            boolean admin) {
        LockerReport report = findReport(reportId);
        AttachmentStage parsed = parseStage(stage);
        if (parsed == AttachmentStage.REPORT && !admin) {
            throw new BusinessException(
                    "ATTACHMENT_STAGE_INVALID", "Technicians add INSPECTION, PROGRESS or RESOLUTION photos");
        }
        assertCanAttachAsStaff(report, actorUserId, admin);
        Long repairLogId = null;
        String effectiveNote = StringUtils.hasText(note) ? note.trim() : defaultStaffAttachmentNote(parsed);
        if (StringUtils.hasText(effectiveNote)) {
            RepairLog log = new RepairLog();
            log.setReportId(report.getId());
            log.setActorUserId(actorUserId);
            log.setNote(effectiveNote);
            repairLogId = repairLogRepository.save(log).getId();
        }
        List<ReportAttachmentResponse> saved = attach(
                report, parsed, requests, actorUserId, repairLogId, rules.reportPhotosPerRequestStaff());
        audit(ActionLog.Entry.of("REPORT_PHOTOS_ADDED", "REPORT", report.getId(), "RPT-" + report.getId())
                .locker(report.getLockerId())
                .change(null, parsed.name() + " (" + saved.size() + " ảnh)")
                .note(effectiveNote), actorUserId, admin);
        return saved;
    }

    private static String defaultStaffAttachmentNote(AttachmentStage stage) {
        return switch (stage) {
            case INSPECTION -> "[XÁC NHẬN HIỆN TRƯỜNG] Đã chụp ảnh xác nhận hiện trường";
            case PROGRESS -> "[TIẾN ĐỘ SỬA CHỮA] Đã cập nhật ảnh trong quá trình sửa";
            case RESOLUTION -> "[NGHIỆM THU THÀNH CÔNG] Đã tải ảnh nghiệm thu";
            case REPORT -> null;
        };
    }

    /// Người upload xoá được khi phiếu chưa đóng; ADMIN xoá được mọi lúc (ảnh nhạy cảm, nhầm phiếu).
    @Transactional
    public void delete(Long reportId, Long attachmentId, Long actorUserId, boolean admin) {
        LockerReport report = findReport(reportId);
        ReportAttachment attachment = attachmentRepository.findById(attachmentId)
                .filter(a -> a.getReportId().equals(reportId))
                .orElseThrow(() -> new NotFoundException("ReportAttachment", attachmentId));
        boolean ownOpenReport = actorUserId != null
                && actorUserId.equals(attachment.getUploadedByUserId())
                && !isClosedReport(report.getStatus());
        if (!admin && !ownOpenReport) {
            throw new BusinessException(
                    "ATTACHMENT_DELETE_FORBIDDEN",
                    "Only the uploader (before resolution) or an admin can delete this image",
                    HttpStatus.FORBIDDEN);
        }
        attachmentRepository.delete(attachment);
        mediaStorage.deleteAfterCommit(attachment.getPublicId());
        audit(ActionLog.Entry.of("REPORT_PHOTO_DELETED", "REPORT", report.getId(), "RPT-" + report.getId())
                .locker(report.getLockerId())
                .change(attachment.getStage() == null ? null : attachment.getStage().name(), null)
                .note(attachment.getCaption()), actorUserId, admin);
    }

    private static boolean isClosedReport(String status) {
        return "RESOLVED".equalsIgnoreCase(status) || "REJECTED".equalsIgnoreCase(status);
    }

    /// Xóa toàn bộ ảnh đính kèm của một phiếu khi phiếu bị xóa
    @Transactional
    public void deleteByReportId(Long reportId) {
        if (reportId == null) {
            return;
        }
        List<ReportAttachment> attachments = attachmentRepository.findByReportIdOrderByCreatedAtAscIdAsc(reportId);
        for (ReportAttachment att : attachments) {
            attachmentRepository.delete(att);
            mediaStorage.deleteAfterCommit(att.getPublicId());
        }
    }

    ReportAttachmentResponse toResponse(ReportAttachment attachment) {
        return new ReportAttachmentResponse(
                attachment.getId(),
                attachment.getReportId(),
                attachment.getRepairLogId(),
                attachment.getStage().name(),
                attachment.getSecureUrl(),
                mediaStorage.thumbnailUrl(attachment.getSecureUrl()),
                attachment.getPublicId(),
                attachment.getFormat(),
                attachment.getBytes(),
                attachment.getWidth(),
                attachment.getHeight(),
                attachment.getCaption(),
                attachment.getLatitude(),
                attachment.getLongitude(),
                attachment.getCapturedAt(),
                attachment.getUploadedByUserId(),
                attachment.getCreatedAt());
    }

    private LockerReport findReport(Long reportId) {
        return reportRepository.findById(reportId).orElseThrow(() -> new NotFoundException("LockerReport", reportId));
    }

    private static void assertReporter(LockerReport report, Long userId) {
        if (userId == null || !userId.equals(report.getUserId())) {
            throw new BusinessException(
                    "REPORT_NOT_OWNED", "Only the reporter can access these photos", HttpStatus.FORBIDDEN);
        }
    }

    private static AttachmentStage parseStage(String stage) {
        if (!StringUtils.hasText(stage)) {
            throw new BusinessException("ATTACHMENT_STAGE_INVALID", "stage is required");
        }
        try {
            return AttachmentStage.valueOf(stage.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new BusinessException("ATTACHMENT_STAGE_INVALID", "Unsupported stage: " + stage);
        }
    }

    private static BusinessException limitExceeded(String message) {
        return new BusinessException("ATTACHMENT_LIMIT_EXCEEDED", message);
    }

    /// Giờ người dùng nhập/chụp khi chuỗi không kèm múi giờ (app mobile bản cũ gửi giờ máy VN).
    static final ZoneId CLIENT_LOCAL_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");

    /// `capturedAt` lưu theo UTC như `createdAt` (web/mobile đều đọc chuỗi trần là UTC).
    /// Chuỗi kèm `Z`/offset ⇒ đổi về UTC; chuỗi trần là giờ máy VN của app mobile ⇒ trừ +07:00.
    /// Trước đây chuỗi trần được lưu nguyên nên ảnh hiện trễ 7 tiếng.
    static LocalDateTime parseCapturedAt(String value) {
        if (!StringUtils.hasText(value)) {
            return null;
        }
        String trimmed = value.trim();
        try {
            return LocalDateTime.parse(trimmed).atZone(CLIENT_LOCAL_ZONE)
                    .withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            // thử dạng có múi giờ bên dưới
        }
        try {
            return OffsetDateTime.parse(trimmed).atZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        } catch (DateTimeParseException ex) {
            throw new BusinessException("CAPTURED_AT_INVALID", "capturedAt must be an ISO-8601 date-time");
        }
    }
}
