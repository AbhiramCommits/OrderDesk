package com.orderdesk.service.api;

import java.util.List;

import com.orderdesk.service.api.dto.ApiDtos.VenueView;
import com.orderdesk.service.order.OrderDispatcher;
import com.orderdesk.service.routing.VenueCatalog;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class VenueController {

    private final VenueCatalog catalog;
    private final OrderDispatcher dispatcher;

    public VenueController(VenueCatalog catalog, OrderDispatcher dispatcher) {
        this.catalog = catalog;
        this.dispatcher = dispatcher;
    }

    @GetMapping("/venues")
    public List<VenueView> venues() {
        List<OrderDispatcher.VenueStatus> statuses = dispatcher.venueStatus();
        return catalog.venues().stream()
                .map(v -> {
                    OrderDispatcher.VenueStatus status = statuses.stream()
                            .filter(s -> s.venue().equals(v.id()))
                            .findFirst()
                            .orElse(new OrderDispatcher.VenueStatus(v.id(), false, 0, 0));
                    return new VenueView(v.id(), status.sessionUp(), v.quote(), v.latencyMicros(),
                            v.rejectRate(), v.capacity(), status.sent(), status.rejected());
                })
                .toList();
    }
}
