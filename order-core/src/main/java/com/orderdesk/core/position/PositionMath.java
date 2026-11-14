package com.orderdesk.core.position;

import java.math.BigDecimal;
import java.math.RoundingMode;

import com.orderdesk.core.domain.Side;

/**
 * Pure position and P&amp;L arithmetic. Long positions are positive, short
 * positions negative. Reducing trades realize P&amp;L against the running
 * average price; a trade that flips the sign realizes the closed portion and
 * opens the remainder at the trade price.
 */
public final class PositionMath {

    private static final int QTY_SCALE = 4;
    private static final int PX_SCALE = 6;

    public record PositionState(BigDecimal netQty, BigDecimal avgPx, BigDecimal realizedPnl) {

        public static PositionState flat() {
            return new PositionState(BigDecimal.ZERO.setScale(QTY_SCALE), BigDecimal.ZERO.setScale(PX_SCALE),
                    BigDecimal.ZERO.setScale(PX_SCALE));
        }
    }

    private PositionMath() {
    }

    public static PositionState apply(PositionState current, Side side, BigDecimal qty, BigDecimal price) {
        BigDecimal signed = side == Side.BUY ? qty : qty.negate();
        BigDecimal net = current.netQty();
        BigDecimal realized = current.realizedPnl();

        if (net.signum() == 0) {
            return new PositionState(signed.setScale(QTY_SCALE, RoundingMode.HALF_UP),
                    price.setScale(PX_SCALE, RoundingMode.HALF_UP), realized);
        }

        boolean sameDirection = net.signum() == signed.signum();
        if (sameDirection) {
            BigDecimal oldAbs = net.abs();
            BigDecimal newAbs = oldAbs.add(qty);
            BigDecimal weighted = current.avgPx().multiply(oldAbs).add(price.multiply(qty))
                    .divide(newAbs, PX_SCALE, RoundingMode.HALF_UP);
            return new PositionState(net.add(signed).setScale(QTY_SCALE, RoundingMode.HALF_UP), weighted, realized);
        }

        BigDecimal closedQty = net.abs().min(qty);
        BigDecimal pnlPerUnit = price.subtract(current.avgPx());
        if (net.signum() < 0) {
            pnlPerUnit = pnlPerUnit.negate();
        }
        realized = realized.add(pnlPerUnit.multiply(closedQty)).setScale(PX_SCALE, RoundingMode.HALF_UP);

        BigDecimal newNet = net.add(signed).setScale(QTY_SCALE, RoundingMode.HALF_UP);
        BigDecimal newAvg;
        if (newNet.signum() == 0) {
            newAvg = BigDecimal.ZERO.setScale(PX_SCALE);
        } else if (newNet.signum() == net.signum()) {
            newAvg = current.avgPx();
        } else {
            newAvg = price.setScale(PX_SCALE, RoundingMode.HALF_UP);
        }
        return new PositionState(newNet, newAvg, realized);
    }

    public static BigDecimal unrealized(PositionState position, BigDecimal markPrice) {
        return markPrice.subtract(position.avgPx()).multiply(position.netQty())
                .setScale(PX_SCALE, RoundingMode.HALF_UP);
    }
}
