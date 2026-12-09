package com.huynqb.laundrylocker.order.service;

import com.huynqb.laundrylocker.common.exception.BusinessException;
import com.huynqb.laundrylocker.order.dto.GeoPlaceResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestToUriTemplate;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/// F1-G20 — app khách tra địa chỉ điểm lấy hàng qua máy chủ: Photon trước, Nominatim dự phòng, có nhớ kết quả.
class DroneGeocodingServiceTest {

    private static final String PHOTON_REVERSE = """
            {"features":[{"geometry":{"coordinates":[106.8098,10.8411]},
              "properties":{"countrycode":"VN","name":"Đại học FPT","street":"Đường D1","housenumber":"7",
                "district":"Thủ Đức","city":"Thành phố Hồ Chí Minh"}}]}
            """;

    private MockRestServiceServer photonServer;
    private MockRestServiceServer nominatimServer;
    private DroneGeocodingService service;

    @BeforeEach
    void setUp() {
        RestClient.Builder photon = RestClient.builder().baseUrl("https://photon.test");
        RestClient.Builder nominatim = RestClient.builder().baseUrl("https://nominatim.test")
                .defaultHeader("User-Agent", "LockR-Test");
        photonServer = MockRestServiceServer.bindTo(photon).build();
        nominatimServer = MockRestServiceServer.bindTo(nominatim).build();
        service = new DroneGeocodingService(photon.build(), nominatim.build(),
                Clock.fixed(Instant.parse("2026-12-09T03:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void reverseUsesPhotonAndRemembersTheAnswer() {
        photonServer.expect(once(), requestTo(org.hamcrest.Matchers.startsWith("https://photon.test/reverse")))
                .andExpect(queryParam("lat", "10.8411"))
                .andExpect(queryParam("lon", "106.8098"))
                .andRespond(withSuccess(PHOTON_REVERSE, MediaType.APPLICATION_JSON));

        Optional<GeoPlaceResponse> first = service.reverse(10.8411, 106.8098);
        Optional<GeoPlaceResponse> second = service.reverse(10.8411, 106.8098);

        assertEquals("Đại học FPT, 7 Đường D1, Thủ Đức, Thành phố Hồ Chí Minh", first.orElseThrow().address());
        assertEquals("PHOTON", first.orElseThrow().source());
        assertEquals(first, second);
        photonServer.verify();
    }

    @Test
    void reverseFallsBackToNominatimWhenPhotonFails() {
        photonServer.expect(once(), requestTo(org.hamcrest.Matchers.startsWith("https://photon.test/reverse")))
                .andRespond(withServerError());
        nominatimServer.expect(once(), requestTo(org.hamcrest.Matchers.startsWith("https://nominatim.test/reverse")))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("User-Agent", "LockR-Test"))
                .andRespond(withSuccess("""
                        {"lat":"10.8411","lon":"106.8098","display_name":"Đường D1, Thủ Đức, TP. Hồ Chí Minh",
                         "address":{"country_code":"vn"}}
                        """, MediaType.APPLICATION_JSON));

        GeoPlaceResponse place = service.reverse(10.8411, 106.8098).orElseThrow();

        assertEquals("Đường D1, Thủ Đức, TP. Hồ Chí Minh", place.address());
        assertEquals("NOMINATIM", place.source());
        nominatimServer.verify();
    }

    @Test
    void reverseIsEmptyWhenBothSourcesFailAndRetriesNextTime() {
        photonServer.expect(org.springframework.test.web.client.ExpectedCount.twice(),
                        requestTo(org.hamcrest.Matchers.startsWith("https://photon.test/reverse")))
                .andRespond(withServerError());
        nominatimServer.expect(org.springframework.test.web.client.ExpectedCount.twice(),
                        requestTo(org.hamcrest.Matchers.startsWith("https://nominatim.test/reverse")))
                .andRespond(withServerError());

        assertTrue(service.reverse(10.8411, 106.8098).isEmpty());
        // Kết quả lỗi không được nhớ: khách bấm "Thử lại" thì gọi lại cả hai nguồn (Nominatim chờ đủ 1 giây).
        assertTrue(service.reverse(10.8411, 106.8098).isEmpty());
        photonServer.verify();
        nominatimServer.verify();
    }

    @Test
    void pointsOutsideVietnamAreIgnored() {
        photonServer.expect(once(), requestTo(org.hamcrest.Matchers.startsWith("https://photon.test/reverse")))
                .andRespond(withSuccess("""
                        {"features":[{"geometry":{"coordinates":[103.85,1.29]},
                          "properties":{"countrycode":"SG","name":"Marina Bay"}}]}
                        """, MediaType.APPLICATION_JSON));
        nominatimServer.expect(once(), requestTo(org.hamcrest.Matchers.startsWith("https://nominatim.test/reverse")))
                .andRespond(withSuccess("""
                        {"lat":"1.29","lon":"103.85","display_name":"Marina Bay","address":{"country_code":"sg"}}
                        """, MediaType.APPLICATION_JSON));

        assertTrue(service.reverse(1.29, 103.85).isEmpty());
    }

    @Test
    void invalidPointIsRejected() {
        BusinessException ex = assertThrows(BusinessException.class, () -> service.reverse(95.0, 106.0));
        assertEquals("GEOCODE_INVALID_POINT", ex.getCode());
    }

    @Test
    void searchEncodesVietnameseQueryDedupesAndCapsResults() {
        StringBuilder features = new StringBuilder();
        for (int i = 0; i < 9; i++) {
            if (i > 0) {
                features.append(',');
            }
            // Hai kết quả đầu trùng địa chỉ ⇒ chỉ giữ một.
            String name = i == 1 ? "Chợ Bến Thành 0" : "Chợ Bến Thành " + i;
            features.append("""
                    {"geometry":{"coordinates":[106.698,10.772]},
                     "properties":{"countrycode":"VN","name":"%s","city":"Thành phố Hồ Chí Minh"}}
                    """.formatted(name));
        }
        photonServer.expect(once(), requestToUriTemplate(
                        "https://photon.test/api/?q={q}&lat=10.7769&lon=106.7009&limit=10", "chợ bến thành"))
                .andRespond(withSuccess("{\"features\":[" + features + "]}", MediaType.APPLICATION_JSON));

        List<GeoPlaceResponse> results = service.search("  chợ   bến thành ");
        List<GeoPlaceResponse> again = service.search("Chợ bến thành");

        assertEquals(6, results.size());
        assertEquals("Chợ Bến Thành 0, Thành phố Hồ Chí Minh", results.get(0).address());
        assertEquals("Chợ Bến Thành 2, Thành phố Hồ Chí Minh", results.get(1).address());
        assertEquals(results, again);
        photonServer.verify();
    }

    @Test
    void shortQueryDoesNotCallAnyService() {
        assertTrue(service.search("ab").isEmpty());
        assertTrue(service.search(null).isEmpty());
        photonServer.verify();
        nominatimServer.verify();
    }
}
