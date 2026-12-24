package com.kaspapulse.nodes;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.Test;

class KasnodesPageTest {
    private static String fixture() throws IOException {
        try (InputStream in = KasnodesPageTest.class.getResourceAsStream("/kasnodes-geography.html")) {
            if (in == null) throw new IllegalStateException("fixture missing");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String pageWithPlacesPayload(String placesJson) {
        String escaped = placesJson.replaceAll("\\s*\\R\\s*", " ").replace("\\", "\\\\").replace("\"", "\\\"");
        return "<html><script>self.__next_f.push([1,\"\\\"places\\\":" + escaped + ",\\\"total\\\":1\"])</script></html>";
    }

    @Test
    void parsesPlacesFromTheRealGeographyPage() throws IOException {
        List<Place> places = KasnodesPage.parsePlaces(fixture());

        assertThat(places).hasSizeGreaterThan(50);
        assertThat(places.stream().mapToInt(Place::nodes).sum()).isGreaterThan(100);
        assertThat(places).allSatisfy(p -> {
            assertThat(p.city()).isNotBlank();
            assertThat(p.cc()).hasSize(2);
            assertThat(p.lat()).isBetween(-90.0, 90.0);
            assertThat(p.lon()).isBetween(-180.0, 180.0);
            assertThat(p.nodes()).isPositive();
        });
    }

    @Test
    void parsesCountryRegionProviderAndTimeZoneBreakdowns() throws IOException {
        Geography geography = KasnodesPage.parseGeography(fixture());

        assertThat(geography.countries()).hasSizeGreaterThan(20);
        assertThat(geography.countries()).allSatisfy(c -> {
            assertThat(c.cc()).hasSize(2);
            assertThat(c.country()).isNotBlank();
            assertThat(c.nodes()).isPositive();
        });
        assertThat(geography.regions()).hasSizeGreaterThanOrEqualTo(5);
        assertThat(geography.worldwideProviders()).hasSizeGreaterThan(10);
        assertThat(geography.worldwideProviders().getFirst().asn()).startsWith("AS");
        assertThat(geography.timeZones()).isNotEmpty();
        assertThat(geography.finishedAt()).isNotBlank();
    }

    @Test
    void parsesAnEscapedNextPayload() {
        String placesJson =
                "[{\"city\":\"Testville\",\"cc\":\"XX\",\"lat\":1.5,\"lon\":2.5,\"nodes\":3}]";

        List<Place> places = KasnodesPage.parsePlaces(pageWithPlacesPayload(placesJson));

        assertThat(places).containsExactly(new Place("Testville", "XX", 1.5, 2.5, 3));
    }

    @Test
    void dropsPlacesWithInvalidCoordinatesOrCountry() {
        String placesJson = """
                [{"city":"Bad","cc":"","lat":500,"lon":2.5,"nodes":2},
                 {"city":"Bad2","cc":"GB","lat":51.5,"lon":-900,"nodes":4},
                 {"city":"Bad3","cc":"GB","lat":51.5,"lon":-0.1,"nodes":0},
                 {"city":"","cc":"GB","lat":51.5,"lon":-0.1,"nodes":4},
                 {"city":"Good","cc":"GB","lat":51.5,"lon":-0.1,"nodes":4}]""";

        List<Place> places = KasnodesPage.parsePlaces(pageWithPlacesPayload(placesJson));

        assertThat(places).containsExactly(new Place("Good", "GB", 51.5, -0.1, 4));
    }

    @Test
    void rejectsUnterminatedPlacesArray() {
        String placesJson = "[{\"city\":\"Good\",\"cc\":\"GB\",\"lat\":51.5,\"lon\":-0.1,\"nodes\":4}";
        String payload = placesJson.replace("\"", "\\\"");
        String html = "<html><script>self.__next_f.push([1,\"\\\"places\\\":" + payload + "\"])</script></html>";

        assertThatThrownBy(() -> KasnodesPage.parsePlaces(html))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsPageWithoutPlaces() {
        assertThatThrownBy(() -> KasnodesPage.parsePlaces("<html></html>"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
