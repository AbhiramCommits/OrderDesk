package com.orderdesk.sim.config;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;
import org.yaml.snakeyaml.Yaml;

@Component
public class VenueConfigLoader {

    private static final Logger log = LoggerFactory.getLogger(VenueConfigLoader.class);

    private final List<VenueConfig> venues;

    public VenueConfigLoader(@Value("${orderdesk.sim.config:classpath:venues.yml}") String location) {
        this.venues = load(location);
        log.info("loaded {} simulated venues from {}", venues.size(), location);
    }

    public List<VenueConfig> venues() {
        return venues;
    }

    private static List<VenueConfig> load(String location) {
        try (InputStream input = open(location)) {
            VenueConfig.VenuesFile file = new Yaml().loadAs(input, VenueConfig.VenuesFile.class);
            if (file == null || file.getVenues() == null || file.getVenues().isEmpty()) {
                throw new IllegalStateException("venues.yml contains no venues");
            }
            return file.getVenues();
        } catch (Exception e) {
            throw new IllegalStateException("cannot load venue config " + location, e);
        }
    }

    private static InputStream open(String location) throws Exception {
        if (location.startsWith("classpath:")) {
            return new ClassPathResource(location.substring("classpath:".length())).getInputStream();
        }
        return Files.newInputStream(Path.of(location));
    }
}
