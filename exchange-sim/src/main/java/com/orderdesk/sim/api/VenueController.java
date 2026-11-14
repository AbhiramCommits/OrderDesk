package com.orderdesk.sim.api;

import java.util.List;

import com.orderdesk.sim.venue.VenueServer;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class VenueController {

    private final VenueServer venueServer;

    public VenueController(VenueServer venueServer) {
        this.venueServer = venueServer;
    }

    @GetMapping("/venues")
    public List<VenueServer.VenueView> venues() {
        return venueServer.views();
    }
}
