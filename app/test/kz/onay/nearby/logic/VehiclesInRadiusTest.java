package kz.onay.nearby.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class VehiclesInRadiusTest {
    private static final double LAT = 43.24;
    private static final double LNG = 76.95;
    private static final double DEG_LAT_M = 111_195.0; // metres per degree of latitude at the Haversine radius
    private static final long NOW = 1_700_000_000L;
    private static final long MAX_AGE = 180L;

    /** A report {@code north} metres north of the centre. */
    private static VehiclePosition v(long device, long route, double north, long ts) {
        return new VehiclePosition(device, route, 0, LAT + north / DEG_LAT_M, LNG, 90.0, ts);
    }

    private static List<Long> devices(List<VehiclePosition> l) {
        List<Long> out = new ArrayList<>();
        for (VehiclePosition p : l) {
            out.add(p.getDeviceId());
        }
        return out;
    }

    private static List<VehiclePosition> select(VehiclePosition... all) {
        return VehiclesInRadius.select(Arrays.asList(all), LAT, LNG, 500.0, NOW, MAX_AGE);
    }

    private static RouteInfo route(long id, String name, int type) {
        return new RouteInfo(id, name, type, Collections.<RouteDirectionInfo>emptyList());
    }

    @Test
    void keepsVehiclesOfAnyRouteInsideTheCircle() {
        assertEquals(Arrays.asList(1L, 2L), devices(select(v(1, 10, 100, NOW), v(2, 77, 300, NOW))));
    }

    @Test
    void dropsVehiclesOutsideTheCircle() {
        assertEquals(Arrays.asList(1L), devices(select(v(1, 10, 100, NOW), v(2, 10, 520, NOW))));
    }

    @Test
    void radiusIsInclusive() {
        VehiclePosition edge = new VehiclePosition(1, 10, 0, LAT + 0.004, LNG, 0, NOW);
        double d = Haversine.distanceMeters(LAT, LNG, edge.getLat(), edge.getLng());
        assertEquals(1, VehiclesInRadius.select(Arrays.asList(edge), LAT, LNG, d, NOW, MAX_AGE).size());
        assertEquals(0, VehiclesInRadius.select(Arrays.asList(edge), LAT, LNG, d - 0.01, NOW, MAX_AGE).size());
    }

    @Test
    void sortsByDistanceThenDevice() {
        assertEquals(Arrays.asList(3L, 1L, 2L, 4L),
                devices(select(v(4, 10, 400, NOW), v(2, 10, 200, NOW), v(1, 11, 200, NOW), v(3, 12, 50, NOW))));
    }

    @Test
    void equalDistanceIsOrderedByDeviceWhateverTheInputOrder() {
        // 32 and 15 land in a hash table in the opposite order of their ids
        assertEquals(Arrays.asList(15L, 32L), devices(select(v(32, 10, 200, NOW), v(15, 11, 200, NOW))));
        assertEquals(Arrays.asList(15L, 32L), devices(select(v(15, 11, 200, NOW), v(32, 10, 200, NOW))));
    }

    @Test
    void newestReportDecidesEvenWhenItLeftTheCircle() {
        // older report inside, newer outside: the vehicle has left and must not be shown
        assertTrue(select(v(1, 10, 100, NOW - 20), v(1, 10, 700, NOW - 5)).isEmpty());
        // older outside, newer inside: shown at the newer place
        List<VehiclePosition> r = select(v(1, 10, 700, NOW - 20), v(1, 10, 100, NOW - 5));
        assertEquals(1, r.size());
        assertEquals(NOW - 5, r.get(0).getTimestampSec());
    }

    @Test
    void staleReportsAreDroppedAndTheAgeLimitIsInclusive() {
        assertEquals(Arrays.asList(1L), devices(select(v(1, 10, 100, NOW - MAX_AGE), v(2, 10, 100, NOW - MAX_AGE - 1))));
    }

    @Test
    void reportSlightlyInTheFutureCountsAsFresh() {
        assertEquals(1, select(v(1, 10, 100, NOW + 30)).size());
    }

    @Test
    void invalidVehicleCoordinatesAreDropped() {
        List<VehiclePosition> r = VehiclesInRadius.select(Arrays.asList(
                new VehiclePosition(1, 10, 0, Double.NaN, LNG, 0, NOW),
                new VehiclePosition(2, 10, 0, 0.0, 0.0, 0, NOW),
                new VehiclePosition(3, 10, 0, 91.0, LNG, 0, NOW)), 0.001, 0.001, 1e9, NOW, MAX_AGE);
        assertTrue(r.isEmpty());
    }

    @Test
    void invalidCentreOrRadiusGivesNothing() {
        List<VehiclePosition> all = Arrays.asList(v(1, 10, 100, NOW));
        assertTrue(VehiclesInRadius.select(all, Double.NaN, LNG, 500, NOW, MAX_AGE).isEmpty());
        assertTrue(VehiclesInRadius.select(all, 0.0, 0.0, 1e9, NOW, MAX_AGE).isEmpty());
        assertTrue(VehiclesInRadius.select(all, 95.0, LNG, 1e9, NOW, MAX_AGE).isEmpty());
        assertTrue(VehiclesInRadius.select(all, LAT, LNG, -1, NOW, MAX_AGE).isEmpty());
        assertTrue(VehiclesInRadius.select(all, LAT, LNG, Double.NaN, NOW, MAX_AGE).isEmpty());
        assertTrue(VehiclesInRadius.select(null, LAT, LNG, 500, NOW, MAX_AGE).isEmpty());
    }

    @Test
    void supportedOnlyDropsKnownOtherTypesAndKeepsUnknownRoutes() {
        List<VehiclePosition> all = Arrays.asList(v(1, 10, 0, NOW), v(2, 11, 0, NOW), v(3, 12, 0, NOW), v(4, 99, 0, NOW));
        List<RouteInfo> known = Arrays.asList(route(10, "12", RouteInfo.TYPE_BUS),
                route(11, "5", RouteInfo.TYPE_TROLLEYBUS), route(12, "M", 2));
        assertEquals(Arrays.asList(1L, 2L, 4L), devices(VehiclesInRadius.supportedOnly(all, known)));
        assertEquals(4, VehiclesInRadius.supportedOnly(all, null).size());
        assertTrue(VehiclesInRadius.supportedOnly(null, known).isEmpty());
    }

    @Test
    void routesOfListsEachRouteOnceInChipOrderWithUnknownDirection() {
        List<VehiclePosition> all = Arrays.asList(v(1, 30, 0, NOW), v(2, 10, 0, NOW), v(3, 30, 0, NOW), v(4, 20, 0, NOW));
        List<RouteInfo> known = Arrays.asList(route(10, "121", RouteInfo.TYPE_BUS),
                route(20, "12A", RouteInfo.TYPE_TROLLEYBUS), route(30, "79", RouteInfo.TYPE_BUS));
        List<RouteAtStop> r = VehiclesInRadius.routesOf(all, known);
        List<String> names = new ArrayList<>();
        for (RouteAtStop x : r) {
            names.add(x.getName());
            assertTrue(!x.isDirectionKnown());
        }
        assertEquals(Arrays.asList("12A", "79", "121"), names);
        assertEquals(RouteInfo.TYPE_TROLLEYBUS, r.get(0).getTypeId());
    }

    @Test
    void routesOfNamesAnUnloadedRouteByItsId() {
        List<RouteAtStop> r = VehiclesInRadius.routesOf(Arrays.asList(v(1, 4242, 0, NOW)), null);
        assertEquals(1, r.size());
        assertEquals("4242", r.get(0).getName());
        assertEquals(RouteInfo.TYPE_BUS, r.get(0).getTypeId());
        assertTrue(VehiclesInRadius.routesOf(null, null).isEmpty());
    }

    @Test
    void routeIdsOfStopsUnitesWithoutDuplicates() {
        Map<Long, List<Long>> byStop = new HashMap<>();
        byStop.put(1L, Arrays.asList(10L, 20L));
        byStop.put(2L, Arrays.asList(20L, 30L));
        assertEquals(Arrays.asList(10L, 20L, 30L), VehiclesInRadius.routeIdsOfStops(Arrays.asList(1L, 2L, 3L), byStop));
        assertTrue(VehiclesInRadius.routeIdsOfStops(null, byStop).isEmpty());
        assertTrue(VehiclesInRadius.routeIdsOfStops(Arrays.asList(1L), null).isEmpty());
    }
}
