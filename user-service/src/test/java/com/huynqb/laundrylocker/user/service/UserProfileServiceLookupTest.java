package com.huynqb.laundrylocker.user.service;

import com.huynqb.laundrylocker.common.dto.UserSummary;
import com.huynqb.laundrylocker.common.media.CloudinaryMediaStorage;
import com.huynqb.laundrylocker.user.model.UserProfile;
import com.huynqb.laundrylocker.user.repository.UserProfileRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class UserProfileServiceLookupTest {

    @Mock private UserProfileRepository repository;
    @Mock private CloudinaryMediaStorage mediaStorage;
    @InjectMocks private UserProfileService service;

    @Test
    void getManyDeduplicatesIdsAndMapsFullName() {
        UserProfile user = new UserProfile();
        user.setId(7L);
        user.setFirstName("Nguyễn");
        user.setLastName("An");
        user.setPhoneNumber("0901234567");
        user.setEmail("an@example.com");
        user.setRoles("CUSTOMER");
        when(repository.findAllById(List.of(7L, 9L))).thenReturn(List.of(user));

        List<UserSummary> result = service.getMany(Arrays.asList(7L, null, 9L, 7L));

        verify(repository).findAllById(List.of(7L, 9L));
        assertEquals(1, result.size());
        assertEquals("Nguyễn An", result.get(0).fullName());
        assertEquals("0901234567", result.get(0).phoneNumber());
    }

    @Test
    void profileViewCarriesNamePartsAndPasswordFlag() {
        UserProfile user = new UserProfile();
        user.setId(7L);
        user.setFirstName("Nguyễn Văn");
        user.setLastName("An");
        user.setRoles("CUSTOMER");
        when(repository.findById(7L)).thenReturn(java.util.Optional.of(user));

        com.huynqb.laundrylocker.user.dto.UserProfileView view = service.getProfileView(7L, false);

        assertEquals("Nguyễn Văn An", view.fullName());
        assertEquals("Nguyễn Văn", view.firstName());
        assertEquals("An", view.lastName());
        assertEquals(false, view.hasPassword());
    }

    @Test
    void getManyKeepsNameOfDeletedAccountsForHistory() {
        UserProfile active = new UserProfile();
        active.setId(7L);
        active.setFirstName("Nguyễn");
        active.setLastName("An");
        active.setStatus("ACTIVE");
        UserProfile deleted = new UserProfile();
        deleted.setId(44L);
        deleted.setFirstName("Trần");
        deleted.setLastName("Bình");
        deleted.setStatus("ACTIVE");
        deleted.setDeletedAt(java.time.LocalDateTime.of(2026, 12, 4, 10, 25));
        when(repository.findAllById(List.of(7L, 44L))).thenReturn(List.of(active));
        when(repository.findDeletedByIds(List.of(44L))).thenReturn(List.of(deleted));

        List<UserSummary> result = service.getMany(List.of(7L, 44L));

        assertEquals(2, result.size());
        assertEquals("ACTIVE", result.get(0).status());
        assertEquals("Trần Bình", result.get(1).fullName());
        assertEquals(UserProfileService.DELETED_STATUS, result.get(1).status());
    }

    @Test
    void adminViewOpensDeletedAccountReadOnly() {
        UserProfile deleted = new UserProfile();
        deleted.setId(44L);
        deleted.setFirstName("Trần");
        deleted.setLastName("Bình");
        deleted.setRoles("CUSTOMER");
        deleted.setStatus("ACTIVE");
        deleted.setDeletedAt(java.time.LocalDateTime.of(2026, 12, 4, 10, 25));
        deleted.setDeletedReason("Khách yêu cầu xoá");
        when(repository.findById(44L)).thenReturn(java.util.Optional.empty());
        when(repository.findDeletedByIds(List.of(44L))).thenReturn(List.of(deleted));

        com.huynqb.laundrylocker.user.dto.AdminUserView view = service.getAdminView(44L);

        assertEquals("Trần Bình", view.fullName());
        assertEquals(UserProfileService.DELETED_STATUS, view.status());
        assertEquals("Khách yêu cầu xoá", view.deletedReason());
        assertEquals(java.time.LocalDateTime.of(2026, 12, 4, 10, 25), view.deletedAt());
    }

    @Test
    void adminViewOfUnknownUserIsNotFound() {
        when(repository.findById(99L)).thenReturn(java.util.Optional.empty());
        when(repository.findDeletedByIds(List.of(99L))).thenReturn(List.of());

        org.junit.jupiter.api.Assertions.assertThrows(
                com.huynqb.laundrylocker.common.exception.NotFoundException.class, () -> service.getAdminView(99L));
    }

    @Test
    void getManyWithoutIdsSkipsDatabase() {
        assertTrue(service.getMany(List.of()).isEmpty());
        assertTrue(service.getMany(null).isEmpty());
        verifyNoInteractions(repository);
    }
}
