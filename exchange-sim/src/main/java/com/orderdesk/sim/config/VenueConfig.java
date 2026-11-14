package com.orderdesk.sim.config;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public class VenueConfig {

    private String id;
    private int port;
    private BigDecimal basePrice = new BigDecimal("100.00");
    private BigDecimal priceOffsetBps = BigDecimal.ZERO;
    private long ackLatencyMs = 10;
    private BigDecimal fillProbability = new BigDecimal("0.9");
    private BigDecimal partialFillProbability = new BigDecimal("0.3");
    private BigDecimal rejectRate = new BigDecimal("0.02");
    private BigDecimal capacity = new BigDecimal("500");
    private long fillDelayMs = 0;

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public int getPort() {
        return port;
    }

    public void setPort(int port) {
        this.port = port;
    }

    public BigDecimal getBasePrice() {
        return basePrice;
    }

    public void setBasePrice(BigDecimal basePrice) {
        this.basePrice = basePrice;
    }

    public BigDecimal getPriceOffsetBps() {
        return priceOffsetBps;
    }

    public void setPriceOffsetBps(BigDecimal priceOffsetBps) {
        this.priceOffsetBps = priceOffsetBps;
    }

    public long getAckLatencyMs() {
        return ackLatencyMs;
    }

    public void setAckLatencyMs(long ackLatencyMs) {
        this.ackLatencyMs = ackLatencyMs;
    }

    public BigDecimal getFillProbability() {
        return fillProbability;
    }

    public void setFillProbability(BigDecimal fillProbability) {
        this.fillProbability = fillProbability;
    }

    public BigDecimal getPartialFillProbability() {
        return partialFillProbability;
    }

    public void setPartialFillProbability(BigDecimal partialFillProbability) {
        this.partialFillProbability = partialFillProbability;
    }

    public BigDecimal getRejectRate() {
        return rejectRate;
    }

    public void setRejectRate(BigDecimal rejectRate) {
        this.rejectRate = rejectRate;
    }

    public BigDecimal getCapacity() {
        return capacity;
    }

    public void setCapacity(BigDecimal capacity) {
        this.capacity = capacity;
    }

    public long getFillDelayMs() {
        return fillDelayMs;
    }

    public void setFillDelayMs(long fillDelayMs) {
        this.fillDelayMs = fillDelayMs;
    }

    public static class VenuesFile {
        private List<VenueConfig> venues = new ArrayList<>();

        public List<VenueConfig> getVenues() {
            return venues;
        }

        public void setVenues(List<VenueConfig> venues) {
            this.venues = venues;
        }
    }
}
