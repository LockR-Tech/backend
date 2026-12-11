package com.huynqb.laundrylocker.user.service;

import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.common.exception.NotFoundException;
import com.huynqb.laundrylocker.common.i18n.ServerText;
import com.huynqb.laundrylocker.common.media.CloudinaryMediaStorage;
import com.huynqb.laundrylocker.common.media.MediaPurpose;
import com.huynqb.laundrylocker.common.media.MediaUpload;
import com.huynqb.laundrylocker.common.media.VerifiedMedia;
import com.huynqb.laundrylocker.common.util.BusinessTime;
import com.huynqb.laundrylocker.user.dto.AdminUserView;
import com.huynqb.laundrylocker.user.dto.DeletedUserView;
import com.huynqb.laundrylocker.user.dto.UserGrowthPoint;
import com.huynqb.laundrylocker.user.dto.UserProfileRequest;
import com.huynqb.laundrylocker.user.model.UserProfile;
import com.huynqb.laundrylocker.user.repository.UserProfileRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class UserProfileService {

    /// Trạng thái admin đặt được cho người dùng; auth-service chặn đăng nhập khi INACTIVE.
    public static final Set<String> USER_STATUSES = Set.of("ACTIVE", "INACTIVE");
    static final int DEFAULT_GROWTH_MONTHS = 12;
    static final int MAX_GROWTH_MONTHS = 36;

    private final UserProfileRepository userProfileRepository;
    private final CloudinaryMediaStorage mediaStorage;
    private BusinessTime time = BusinessTime.system();

    void setTime(BusinessTime time) {
        this.time = time;
    }

    /// Chuẩn hoá trạng thái do admin gửi; ngoài ACTIVE/INACTIVE (kể cả thiếu) ⇒ 400.
    public static String requireValidStatus(String status) {
        String normalized = status == null ? "" : status.trim().toUpperCase(java.util.Locale.ROOT);
        if (!USER_STATUSES.contains(normalized)) {
            throw new BusinessException(
                    "USER_STATUS_INVALID",
                    "Trạng thái người dùng phải là ACTIVE hoặc INACTIVE" + (status == null ? "" : " (nhận: " + status + ")"));
        }
        return normalized;
    }

    @Transactional
    public UserSummary create(UserProfileRequest request) {
        UserProfile user = new UserProfile();
        apply(user, request);
        return toSummary(userProfileRepository.save(user));
    }

    /// Chặn trùng trước khi ghi. Không có bước này thì ràng buộc UNIQUE của DB
    /// mới là thứ báo lỗi, và thông báo trả về chỉ là chuỗi constraint violation
    /// nên admin không biết trùng email hay trùng số điện thoại.
    @Transactional(readOnly = true)
    public void assertUnique(String email, String phoneNumber) {
        if (org.springframework.util.StringUtils.hasText(email)
                && userProfileRepository.findFirstByEmailIgnoreCase(email).isPresent()) {
            throw new com.huynqb.laundrylocker.common.exception.BusinessException(
                    "USER_EMAIL_TAKEN",
                    "Email đã được dùng cho người dùng khác: " + email,
                    org.springframework.http.HttpStatus.CONFLICT);
        }
        if (org.springframework.util.StringUtils.hasText(phoneNumber)
                && userProfileRepository.findFirstByPhoneNumber(phoneNumber).isPresent()) {
            throw new com.huynqb.laundrylocker.common.exception.BusinessException(
                    "USER_PHONE_TAKEN",
                    "Số điện thoại đã được dùng cho người dùng khác: " + phoneNumber,
                    org.springframework.http.HttpStatus.CONFLICT);
        }
    }

    /// Như {@link #assertUnique} nhưng bỏ qua chính người dùng đang sửa — chạy trước khi đồng bộ
    /// định danh sang auth-service để không đổi bên auth rồi mới vấp UNIQUE bên hồ sơ.
    @Transactional(readOnly = true)
    public void assertUniqueForUpdate(Long id, String email, String phoneNumber) {
        if (StringUtils.hasText(email)
                && userProfileRepository.findFirstByEmailIgnoreCase(email.trim())
                        .filter(other -> !other.getId().equals(id)).isPresent()) {
            throw new BusinessException(
                    "USER_EMAIL_TAKEN", "Email đã được dùng cho người dùng khác: " + email.trim(), HttpStatus.CONFLICT);
        }
        if (StringUtils.hasText(phoneNumber)
                && userProfileRepository.findFirstByPhoneNumber(phoneNumber.trim())
                        .filter(other -> !other.getId().equals(id)).isPresent()) {
            throw new BusinessException(
                    "USER_PHONE_TAKEN", "Số điện thoại đã được dùng cho người dùng khác: " + phoneNumber.trim(),
                    HttpStatus.CONFLICT);
        }
    }

    @Transactional
    public UserSummary update(Long id, UserProfileRequest request) {
        UserProfile user = find(id);
        apply(user, request);
        return toSummary(userProfileRepository.save(user));
    }

    @Transactional(readOnly = true)
    public UserSummary get(Long id) {
        return toSummary(find(id));
    }

    /// Hồ sơ của chính người dùng (`GET /api/user/profile`); `hasPassword` do controller lấy từ auth-service.
    @Transactional(readOnly = true)
    public com.huynqb.laundrylocker.user.dto.UserProfileView getProfileView(Long id, boolean hasPassword) {
        UserProfile user = find(id);
        UserSummary summary = toSummary(user);
        return new com.huynqb.laundrylocker.user.dto.UserProfileView(
                summary.id(),
                summary.email(),
                summary.phoneNumber(),
                summary.fullName(),
                user.getFirstName(),
                user.getLastName(),
                user.getBirthday(),
                summary.status(),
                summary.roles(),
                summary.imageUrl(),
                hasPassword,
                user.isTermsAccepted(),
                user.getTermsAcceptedAt(),
                user.getTermsVersion(),
                user.getLanguage());
    }

    /// Người dùng bấm "Đồng ý" Điều khoản dịch vụ trên app. Gọi lại với cùng phiên bản không đổi mốc đồng ý.
    @Transactional
    public com.huynqb.laundrylocker.user.dto.UserProfileView acceptTerms(Long id, String version, boolean hasPassword) {
        UserProfile user = find(id);
        String accepted = StringUtils.hasText(version) ? version.trim() : null;
        if (accepted != null && accepted.length() > 30) {
            throw new BusinessException("TERMS_VERSION_INVALID", "Phiên bản điều khoản không hợp lệ");
        }
        if (!user.isTermsAccepted() || !java.util.Objects.equals(user.getTermsVersion(), accepted)) {
            user.setTermsAccepted(true);
            user.setTermsAcceptedAt(LocalDateTime.now());
            user.setTermsVersion(accepted);
            userProfileRepository.save(user);
        }
        return getProfileView(id, hasPassword);
    }

    /// App báo ngôn ngữ đang chọn (lúc đăng nhập và mỗi lần đổi) để thư/SMS gửi ngoài app dùng đúng ngôn ngữ.
    @Transactional
    public String updateLanguage(Long id, String language) {
        String normalized = ServerText.wantsEnglish(language) ? "en" : "vi";
        UserProfile user = find(id);
        if (!normalized.equals(user.getLanguage())) {
            user.setLanguage(normalized);
            userProfileRepository.save(user);
        }
        return normalized;
    }

    @Transactional(readOnly = true)
    public UserSummary getByPhone(String phoneNumber) {
        return userProfileRepository
                .findFirstByPhoneNumber(phoneNumber)
                .map(this::toSummary)
                .orElseThrow(
                        () ->
                                new com.huynqb.laundrylocker.common.exception.BusinessException(
                                        "USER_NOT_FOUND", "No user with phone " + phoneNumber));
    }

    @Transactional(readOnly = true)
    public UserSummary getByEmail(String email) {
        String normalized = email == null ? "" : email.trim();
        return userProfileRepository
                .findFirstByEmailIgnoreCase(normalized)
                .filter(user -> "ACTIVE".equalsIgnoreCase(user.getStatus()))
                .map(this::toSummary)
                .orElseThrow(() -> new com.huynqb.laundrylocker.common.exception.BusinessException(
                        "USER_NOT_FOUND", "No active user for email"));
    }

    /// Trạng thái trả cho tài khoản đã xoá mềm trong tra cứu lịch sử / chi tiết admin (chỉ xem).
    public static final String DELETED_STATUS = "DELETED";

    /// Tra cứu theo lô cho các màn hình báo cáo admin (order/payment-service ghép
    /// tên khách). Id không tồn tại bị bỏ qua thay vì lỗi cả lô. Tài khoản đã xoá mềm vẫn trả về
    /// (giữ tên, `status = DELETED`) để lịch sử đơn, thanh toán, hoàn tiền không mất tên chủ cũ.
    @Transactional(readOnly = true)
    public List<UserSummary> getMany(java.util.Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return List.of();
        }
        List<Long> distinct = ids.stream().filter(java.util.Objects::nonNull).distinct().toList();
        List<UserSummary> result = new java.util.ArrayList<>(
                userProfileRepository.findAllById(distinct).stream().map(this::toSummary).toList());
        Set<Long> found = result.stream().map(UserSummary::id).collect(java.util.stream.Collectors.toSet());
        List<Long> missing = distinct.stream().filter(id -> !found.contains(id)).toList();
        if (!missing.isEmpty()) {
            List<UserProfile> deleted = userProfileRepository.findDeletedByIds(missing);
            if (deleted != null) {
                deleted.forEach(user -> result.add(toSummary(user)));
            }
        }
        return result;
    }

    @Transactional(readOnly = true)
    public List<UserSummary> list() {
        return userProfileRepository.findAll().stream().map(this::toSummary).toList();
    }

    @Transactional(readOnly = true)
    public List<UserSummary> listByRole(String role) {
        String expected = role == null ? "" : role.trim().toUpperCase();
        return userProfileRepository.findAll().stream()
                .filter(user -> "ACTIVE".equalsIgnoreCase(user.getStatus()))
                .filter(user -> parseRoles(user.getRoles()).contains(expected))
                .map(this::toSummary)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<com.huynqb.laundrylocker.user.dto.AdminUserView> listAdminViews(
            String search, String status, String role) {
        String q = search == null ? null : search.toLowerCase();
        return userProfileRepository.findAll().stream()
                .filter(u -> {
                    if (status != null && !status.equalsIgnoreCase(u.getStatus())) return false;
                    if (role != null && !u.getRoles().toLowerCase().contains(role.toLowerCase())) return false;
                    if (q != null) {
                        String name = ((u.getFirstName() == null ? "" : u.getFirstName()) + " "
                                + (u.getLastName() == null ? "" : u.getLastName())).toLowerCase();
                        String email = u.getEmail() == null ? "" : u.getEmail().toLowerCase();
                        if (!name.contains(q) && !email.contains(q)) return false;
                    }
                    return true;
                })
                .map(this::toAdminView)
                .toList();
    }

    /// Chi tiết một người dùng cho web admin (có createdAt/updatedAt); controller ghép provider từ auth.
    /// Tài khoản đã xoá mềm vẫn mở được ở chế độ chỉ xem (status DELETED, kèm lúc/lý do xoá) để admin tra lịch sử.
    @Transactional(readOnly = true)
    public AdminUserView getAdminView(Long id) {
        UserProfile user = userProfileRepository.findById(id).orElseGet(() -> {
            List<UserProfile> deleted = userProfileRepository.findDeletedByIds(List.of(id));
            if (deleted == null || deleted.isEmpty()) {
                throw new NotFoundException("User", id);
            }
            return deleted.get(0);
        });
        return toAdminView(user);
    }

    /// Người dùng mới theo tháng, `months` tháng gần nhất tính cả tháng hiện tại (giờ Việt Nam),
    /// tháng không có ai vẫn trả 0. `months` ngoài 1..36 bị kẹp về biên.
    @Transactional(readOnly = true)
    public List<UserGrowthPoint> growth(Integer months) {
        int span = Math.max(1, Math.min(MAX_GROWTH_MONTHS, months == null ? DEFAULT_GROWTH_MONTHS : months));
        YearMonth current = YearMonth.from(time.today());
        YearMonth first = current.minusMonths(span - 1L);
        Map<YearMonth, Long> counts = new java.util.HashMap<>();
        for (LocalDateTime createdAt : userProfileRepository.findCreatedAtSince(time.startOfDay(first.atDay(1)))) {
            if (createdAt != null) {
                counts.merge(YearMonth.from(time.businessDate(createdAt)), 1L, Long::sum);
            }
        }
        List<UserGrowthPoint> points = new java.util.ArrayList<>(span);
        for (YearMonth month = first; !month.isAfter(current); month = month.plusMonths(1)) {
            points.add(new UserGrowthPoint(month.toString(), counts.getOrDefault(month, 0L)));
        }
        return points;
    }

    /// Xoá hẳn — chỉ để gỡ hồ sơ vừa tạo khi tạo tài khoản đăng nhập thất bại.
    @Transactional
    public void delete(Long id) {
        userProfileRepository.delete(find(id));
    }

    @Transactional
    public void softDelete(Long id, String reason, Long actorUserId) {
        UserProfile user = find(id);
        user.setDeletedAt(LocalDateTime.now());
        user.setDeletedBy(actorUserId);
        user.setDeletedReason(reason);
        userProfileRepository.save(user);
    }

    @Transactional(readOnly = true)
    public List<DeletedUserView> listDeleted() {
        return userProfileRepository.findDeleted().stream()
                .map(row -> new DeletedUserView(
                        row.getId(),
                        row.getEmail(),
                        row.getPhoneNumber(),
                        (Objects.toString(row.getFirstName(), "") + " " + Objects.toString(row.getLastName(), "")).trim(),
                        row.getDeletedAt(),
                        row.getDeletedReason()))
                .toList();
    }

    @Transactional
    public UserSummary updateStatus(Long id, String status) {
        String normalized = requireValidStatus(status);
        UserProfile user = find(id);
        user.setStatus(normalized);
        return toSummary(userProfileRepository.save(user));
    }

    @Transactional
    public UserSummary updateRoles(Long id, Set<String> roles) {
        UserProfile user = find(id);
        user.setRoles(
                roles == null || roles.isEmpty()
                        ? "USER"
                        : roles.stream().map(String::toUpperCase).collect(Collectors.joining(",")));
        return toSummary(userProfileRepository.save(user));
    }

    /// API cũ nhận URL tuỳ ý — giữ để tương thích; client mới gửi MediaUpload.
    @Transactional
    public UserSummary updateAvatar(Long id, String imageUrl) {
        UserProfile user = find(id);
        String previous = user.getImageUrl();
        user.setImageUrl(StringUtils.hasText(imageUrl) ? imageUrl : null);
        UserSummary saved = toSummary(userProfileRepository.save(user));
        mediaStorage.deleteReplacedAfterCommit(previous, user.getImageUrl());
        return saved;
    }

    /// Ảnh đại diện đã upload lên Cloudinary (ADR-0004). `actorUserId` là người upload —
    /// chính người dùng, hoặc ADMIN khi đổi hộ.
    @Transactional
    public UserSummary updateAvatar(Long id, MediaUpload upload, Long actorUserId) {
        VerifiedMedia media = mediaStorage.verify(upload, MediaPurpose.AVATAR, actorUserId);
        return updateAvatar(id, media.secureUrl());
    }

    @Transactional
    public UserSummary removeAvatar(Long id) {
        return updateAvatar(id, (String) null);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> statistics(Long userId) {
        return Map.of("userId", userId, "profileComplete", true);
    }

    private UserProfile find(Long id) {
        return userProfileRepository.findById(id).orElseThrow(() -> new NotFoundException("User", id));
    }

    private void apply(UserProfile user, UserProfileRequest request) {
        if (request.email() != null) {
            user.setEmail(request.email());
        }
        if (request.phoneNumber() != null) {
            user.setPhoneNumber(request.phoneNumber());
        }
        if (request.firstName() != null) {
            user.setFirstName(request.firstName());
        }
        if (request.lastName() != null) {
            user.setLastName(request.lastName());
        }
        if (request.birthday() != null) {
            user.setBirthday(request.birthday());
        }
        // Form hồ sơ không gửi ảnh ⇒ giữ avatar hiện tại; đổi/xoá avatar qua /avatar.
        if (StringUtils.hasText(request.imageUrl())) {
            user.setImageUrl(request.imageUrl());
        }
        // Request không gửi trạng thái ⇒ giữ trạng thái hiện tại (trước đây bị reset về ACTIVE, tức
        // sửa hồ sơ là vô tình mở khoá người dùng); hồ sơ mới mặc định ACTIVE.
        if (StringUtils.hasText(request.status())) {
            user.setStatus(requireValidStatus(request.status()));
        } else if (!StringUtils.hasText(user.getStatus())) {
            user.setStatus("ACTIVE");
        }
        if (request.roles() != null && !request.roles().isEmpty()) {
            user.setRoles(request.roles().stream().map(String::toUpperCase).collect(Collectors.joining(",")));
        } else if (!StringUtils.hasText(user.getRoles())) {
            user.setRoles("USER");
        }
    }

    private AdminUserView toAdminView(UserProfile u) {
        return new AdminUserView(
                u.getId(),
                u.getEmail(),
                u.getPhoneNumber(),
                ((u.getFirstName() == null ? "" : u.getFirstName())
                        + " "
                        + (u.getLastName() == null ? "" : u.getLastName()))
                        .trim(),
                effectiveStatus(u),
                parseRoles(u.getRoles()),
                u.getCreatedAt(),
                u.getUpdatedAt(),
                null,
                null,
                u.getImageUrl(),
                u.isTermsAccepted(),
                u.getTermsAcceptedAt(),
                u.getTermsVersion(),
                u.getBirthday(),
                null,
                null,
                u.getDeletedAt(),
                u.getDeletedReason());
    }

    /// Tài khoản đã xoá mềm luôn báo `DELETED` (không còn đăng nhập được) dù cột status còn ACTIVE.
    private static String effectiveStatus(UserProfile user) {
        return user.getDeletedAt() != null ? DELETED_STATUS : user.getStatus();
    }

    private UserSummary toSummary(UserProfile user) {
        String fullName =
                ((user.getFirstName() == null ? "" : user.getFirstName())
                        + " "
                        + (user.getLastName() == null ? "" : user.getLastName()))
                        .trim();
        return new UserSummary(
                user.getId(),
                user.getEmail(),
                user.getPhoneNumber(),
                fullName,
                effectiveStatus(user),
                parseRoles(user.getRoles()),
                user.getImageUrl(),
                user.getLanguage());
    }

    private Set<String> parseRoles(String roles) {
        if (!StringUtils.hasText(roles)) {
            return Set.of("USER");
        }
        return List.of(roles.split(",")).stream()
                .map(String::trim)
                .filter(StringUtils::hasText)
                .map(String::toUpperCase)
                .collect(Collectors.toSet());
    }
}
