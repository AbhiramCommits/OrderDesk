package com.orderdesk.service.api;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import com.orderdesk.core.position.PositionMath;
import com.orderdesk.service.api.dto.ApiDtos.PositionView;
import com.orderdesk.service.persistence.PositionRepository;
import com.orderdesk.service.risk.ReferencePriceService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/positions")
public class PositionController {

    private final PositionRepository positions;
    private final ReferencePriceService referencePrices;

    public PositionController(PositionRepository positions, ReferencePriceService referencePrices) {
        this.positions = positions;
        this.referencePrices = referencePrices;
    }

    @GetMapping
    public List<PositionView> positions() {
        List<PositionView> result = new ArrayList<>();
        for (PositionRepository.PositionRow row : positions.findAll()) {
            BigDecimal mark = referencePrices.price(row.symbol());
            PositionMath.PositionState state = new PositionMath.PositionState(row.netQty(), row.avgPx(),
                    row.realizedPnl());
            BigDecimal unrealized = PositionMath.unrealized(state, mark);
            result.add(PositionView.from(row, mark, unrealized));
        }
        return result;
    }
}
