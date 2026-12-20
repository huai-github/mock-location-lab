package com.huai.mocklab;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class PlaceSearchServiceTest {
    @Test
    public void requestUrlsEncodeQueryAndCarryMapBias() throws Exception {
        String query = "浪潮 园区&x";
        String photon = PlaceSearchService.photonUrl(query, 36.687853, 117.269474);
        String encoded = URLEncoder.encode(query, StandardCharsets.UTF_8.name()).replace("+", "%20");
        assertTrue(photon.startsWith("https://photon.komoot.io/api/?q="));
        assertTrue(photon.contains("q=" + encoded));
        assertTrue(photon.contains("limit=6"));
        assertTrue(photon.contains("lat=36.68785"));
        assertTrue(photon.contains("lon=117.26947"));
        assertFalse(photon.contains(" "));

        String nominatim = PlaceSearchService.nominatimUrl("泉城广场");
        assertTrue(nominatim.startsWith("https://nominatim.openstreetmap.org/search?format=jsonv2"));
        assertTrue(nominatim.contains("limit=6"));
        assertTrue(nominatim.contains("q=" + URLEncoder.encode("泉城广场", "UTF-8").replace("+", "%20")));
    }

    @Test
    public void photonGeoJsonIsParsedIntoNamesAddressesAndCoordinates() throws Exception {
        String json = "{\"type\":\"FeatureCollection\",\"features\":["
                + "{\"type\":\"Feature\",\"properties\":{\"name\":\"浪潮产业园\",\"city\":\"济南市\",\"state\":\"山东省\",\"country\":\"中国\"},"
                + "\"geometry\":{\"type\":\"Point\",\"coordinates\":[117.269474,36.687853]}},"
                + "{\"type\":\"Feature\",\"properties\":{\"street\":\"泉城路\",\"housenumber\":\"1号\",\"city\":\"济南市\",\"country\":\"中国\"},"
                + "\"geometry\":{\"type\":\"Point\",\"coordinates\":[117.02,36.67]}},"
                + "{\"type\":\"Feature\",\"properties\":{\"name\":\"坏坐标\"},"
                + "\"geometry\":{\"type\":\"Point\",\"coordinates\":[200,36]}},"
                + "{\"type\":\"Feature\",\"properties\":{\"name\":\"缺几何\"}}]}";
        List<SearchResult> results = PlaceSearchService.parsePhoton(json);
        assertEquals(2, results.size());

        SearchResult first = results.get(0);
        assertEquals("浪潮产业园", first.name);
        assertEquals("济南市 · 山东省 · 中国", first.address);
        assertEquals(36.687853, first.latitude, 0.0);
        assertEquals(117.269474, first.longitude, 0.0);
        assertEquals("OpenStreetMap · Photon", first.source);

        SearchResult second = results.get(1);
        assertEquals("泉城路 1号", second.name);
        assertEquals("济南市 · 中国", second.address);
        assertEquals(36.67, second.latitude, 0.0);
        assertEquals(117.02, second.longitude, 0.0);
    }

    @Test
    public void nominatimJsonIsParsedAndInvalidRowsSkipped() throws Exception {
        String json = "["
                + "{\"lat\":\"36.687853\",\"lon\":\"117.269474\",\"name\":\"浪潮产业园M01楼\","
                + "\"display_name\":\"浪潮产业园M01楼, 济南市, 山东省, 中国\"},"
                + "{\"lat\":\"not-a-number\",\"lon\":\"117.0\",\"display_name\":\"损坏行\"},"
                + "{\"lat\":\"36.67\",\"lon\":\"117.02\",\"display_name\":\"泉城广场, 济南市, 中国\"}]";
        List<SearchResult> results = PlaceSearchService.parseNominatim(json);
        assertEquals(2, results.size());
        assertEquals("浪潮产业园M01楼", results.get(0).name);
        assertEquals("浪潮产业园M01楼, 济南市, 山东省, 中国", results.get(0).address);
        assertEquals(36.687853, results.get(0).latitude, 0.0);
        assertEquals("泉城广场", results.get(1).name);
        assertEquals("OpenStreetMap · Nominatim", results.get(1).source);
    }

    @Test
    public void emptyResponsesProduceEmptyLists() throws Exception {
        assertTrue(PlaceSearchService.parsePhoton("{\"type\":\"FeatureCollection\",\"features\":[]}").isEmpty());
        assertTrue(PlaceSearchService.parseNominatim("[]").isEmpty());
    }
}
