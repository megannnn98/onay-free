package kz.onay.nearby.logic;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Vehicles around a point, whatever stop or route they belong to. The server answers positions only per route,
 * so the caller asks for the routes of the stops around the point and this class keeps what is really inside.
 */
public final class VehiclesInRadius {
    private VehiclesInRadius() {
    }

    /**
     * Keeps fresh vehicles whose newest report lies within {@code radiusMeters} (inclusive) of the centre.
     * The newest report of a device is chosen first: a vehicle that has just left the circle is not brought
     * back by an older report from inside it. A report slightly in the future counts as fresh, as in
     * {@link VehicleFilter}. Sorted by distance, then device id.
     */
    public static List<VehiclePosition> select(List<VehiclePosition> all, double centerLat, double centerLng,
            double radiusMeters, long nowSec, long maxAgeSec) {
        if (all == null || !validCoordinates(centerLat, centerLng)) {
            return Collections.emptyList();
        }
        Map<Long, VehiclePosition> newest = new HashMap<>();
        for (VehiclePosition p : all) {
            if (p == null || !validCoordinates(p.getLat(), p.getLng())) {
                continue;
            }
            if (nowSec - p.getTimestampSec() > maxAgeSec) {
                continue;
            }
            VehiclePosition seen = newest.get(p.getDeviceId());
            if (seen == null || p.getTimestampSec() > seen.getTimestampSec()) {
                newest.put(p.getDeviceId(), p);
            }
        }
        final Map<Long, Double> distance = new HashMap<>();
        List<VehiclePosition> out = new ArrayList<>();
        for (VehiclePosition p : newest.values()) {
            double d = Haversine.distanceMeters(centerLat, centerLng, p.getLat(), p.getLng());
            if (d <= radiusMeters) {
                distance.put(p.getDeviceId(), d);
                out.add(p);
            }
        }
        Collections.sort(out, new Comparator<VehiclePosition>() {
            @Override
            public int compare(VehiclePosition a, VehiclePosition b) {
                int c = Double.compare(distance.get(a.getDeviceId()), distance.get(b.getDeviceId()));
                return c != 0 ? c : Long.compare(a.getDeviceId(), b.getDeviceId());
            }
        });
        return out;
    }

    /**
     * Drops vehicles of routes known to be neither a bus nor a trolleybus. A route that is not loaded yet
     * stays: hiding a real bus only because its name did not arrive would be worse than a bare number.
     */
    public static List<VehiclePosition> supportedOnly(List<VehiclePosition> vehicles, Collection<RouteInfo> known) {
        if (vehicles == null) {
            return Collections.emptyList();
        }
        Map<Long, RouteInfo> byId = byId(known);
        List<VehiclePosition> out = new ArrayList<>();
        for (VehiclePosition p : vehicles) {
            RouteInfo r = byId.get(p.getRouteId());
            if (r == null || RoutesAtStopSelector.isSupportedType(r.getTypeId())) {
                out.add(p);
            }
        }
        return out;
    }

    /**
     * One entry per route of the vehicles, in chip order. The direction is left unknown: around a point
     * every direction counts. A route that is not loaded is named by its id and drawn as a bus.
     */
    public static List<RouteAtStop> routesOf(List<VehiclePosition> vehicles, Collection<RouteInfo> known) {
        if (vehicles == null || vehicles.isEmpty()) {
            return new ArrayList<>();
        }
        Map<Long, RouteInfo> byId = byId(known);
        Set<Long> ids = new LinkedHashSet<>();
        for (VehiclePosition p : vehicles) {
            ids.add(p.getRouteId());
        }
        List<RouteAtStop> out = new ArrayList<>();
        for (Long id : ids) {
            RouteInfo r = byId.get(id);
            out.add(r == null
                    ? new RouteAtStop(id, String.valueOf(id), RouteInfo.TYPE_BUS, Collections.<Integer>emptyList())
                    : new RouteAtStop(id, r.getName(), r.getTypeId(), Collections.<Integer>emptyList()));
        }
        RoutesAtStopSelector.sortByName(out);
        return out;
    }

    /** Route ids of the given stops, each once, in the order first met. Unknown stops are skipped. */
    public static List<Long> routeIdsOfStops(Collection<Long> stopIds, Map<Long, ? extends Collection<Long>> routesByStop) {
        if (stopIds == null || routesByStop == null) {
            return new ArrayList<>();
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (Long stop : stopIds) {
            Collection<Long> routes = routesByStop.get(stop);
            if (routes != null) {
                ids.addAll(routes);
            }
        }
        return new ArrayList<>(ids);
    }

    private static Map<Long, RouteInfo> byId(Collection<RouteInfo> known) {
        Map<Long, RouteInfo> byId = new HashMap<>();
        if (known != null) {
            for (RouteInfo r : known) {
                if (r != null) {
                    byId.put(r.getId(), r);
                }
            }
        }
        return byId;
    }

    private static boolean validCoordinates(double lat, double lng) {
        return !Double.isNaN(lat) && !Double.isNaN(lng)
                && lat >= -90.0 && lat <= 90.0 && lng >= -180.0 && lng <= 180.0
                && !(lat == 0.0 && lng == 0.0);
    }
}
