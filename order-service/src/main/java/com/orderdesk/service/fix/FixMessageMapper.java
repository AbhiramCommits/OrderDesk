package com.orderdesk.service.fix;

import java.math.BigDecimal;

import com.orderdesk.core.domain.CancelRequest;
import com.orderdesk.core.domain.OrderRequest;
import com.orderdesk.core.domain.OrderType;
import com.orderdesk.core.domain.ReplaceRequest;
import com.orderdesk.core.domain.Side;
import com.orderdesk.core.domain.TimeInForce;
import quickfix.FieldNotFound;
import quickfix.Message;
import quickfix.field.ClOrdID;
import quickfix.field.OrdType;
import quickfix.field.OrderQty;
import quickfix.field.OrigClOrdID;
import quickfix.field.Price;
import quickfix.field.Symbol;

/**
 * Maps FIX 4.4 messages onto the domain. Every mapping failure is a business
 * reject (thrown as {@link FixValidationException}), never a session error.
 */
public final class FixMessageMapper {

    private FixMessageMapper() {
    }

    public static OrderRequest toOrderRequest(Message message) {
        try {
            String clOrdId = message.getString(ClOrdID.FIELD);
            String account = message.isSetField(1) ? message.getString(1) : "DEFAULT";
            String symbol = message.getString(Symbol.FIELD);
            Side side = toSide(message.getChar(quickfix.field.Side.FIELD));
            OrderType orderType = toOrderType(message.getChar(OrdType.FIELD));
            TimeInForce tif = toTif(message.isSetField(quickfix.field.TimeInForce.FIELD) ? message.getChar(quickfix.field.TimeInForce.FIELD) : '0');
            BigDecimal qty = message.getDecimal(OrderQty.FIELD);
            BigDecimal price = message.isSetField(Price.FIELD) ? message.getDecimal(Price.FIELD) : null;
            return new OrderRequest(clOrdId, account, symbol, side, orderType, tif, qty, price);
        } catch (FieldNotFound | IllegalArgumentException e) {
            throw new FixValidationException("invalid NewOrderSingle: " + e.getMessage(), e);
        }
    }

    public static CancelRequest toCancelRequest(Message message) {
        try {
            String origClOrdId = message.getString(OrigClOrdID.FIELD);
            String clOrdId = message.isSetField(ClOrdID.FIELD) ? message.getString(ClOrdID.FIELD) : origClOrdId;
            String symbol = message.getString(Symbol.FIELD);
            Side side = toSide(message.getChar(quickfix.field.Side.FIELD));
            BigDecimal qty = message.isSetField(OrderQty.FIELD) ? message.getDecimal(OrderQty.FIELD) : null;
            return new CancelRequest(clOrdId, origClOrdId, symbol, side, qty);
        } catch (FieldNotFound | IllegalArgumentException e) {
            throw new FixValidationException("invalid OrderCancelRequest: " + e.getMessage(), e);
        }
    }

    public static ReplaceRequest toReplaceRequest(Message message) {
        try {
            String origClOrdId = message.getString(OrigClOrdID.FIELD);
            String clOrdId = message.isSetField(ClOrdID.FIELD) ? message.getString(ClOrdID.FIELD) : origClOrdId;
            BigDecimal qty = message.isSetField(OrderQty.FIELD) ? message.getDecimal(OrderQty.FIELD) : null;
            BigDecimal price = message.isSetField(Price.FIELD) ? message.getDecimal(Price.FIELD) : null;
            return new ReplaceRequest(origClOrdId, clOrdId, qty, price);
        } catch (FieldNotFound | IllegalArgumentException e) {
            throw new FixValidationException("invalid OrderCancelReplaceRequest: " + e.getMessage(), e);
        }
    }

    public static Side toSide(char fixSide) {
        return switch (fixSide) {
            case quickfix.field.Side.BUY -> Side.BUY;
            case quickfix.field.Side.SELL -> Side.SELL;
            default -> throw new IllegalArgumentException("unsupported side " + fixSide);
        };
    }

    public static char toFixSide(Side side) {
        return side == com.orderdesk.core.domain.Side.BUY
                ? quickfix.field.Side.BUY : quickfix.field.Side.SELL;
    }

    private static OrderType toOrderType(char fixType) {
        return switch (fixType) {
            case OrdType.MARKET -> OrderType.MARKET;
            case OrdType.LIMIT -> OrderType.LIMIT;
            default -> throw new IllegalArgumentException("unsupported order type " + fixType);
        };
    }

    public static char toFixOrderType(OrderType type) {
        return type == OrderType.MARKET ? OrdType.MARKET : OrdType.LIMIT;
    }

    private static TimeInForce toTif(char fixTif) {
        return switch (fixTif) {
            case quickfix.field.TimeInForce.DAY -> TimeInForce.DAY;
            case quickfix.field.TimeInForce.GOOD_TILL_CANCEL -> TimeInForce.GTC;
            case quickfix.field.TimeInForce.IMMEDIATE_OR_CANCEL -> TimeInForce.IOC;
            case quickfix.field.TimeInForce.FILL_OR_KILL -> TimeInForce.FOK;
            default -> TimeInForce.DAY;
        };
    }

    public static char toFixTif(TimeInForce tif) {
        return switch (tif) {
            case DAY -> quickfix.field.TimeInForce.DAY;
            case GTC -> quickfix.field.TimeInForce.GOOD_TILL_CANCEL;
            case IOC -> quickfix.field.TimeInForce.IMMEDIATE_OR_CANCEL;
            case FOK -> quickfix.field.TimeInForce.FILL_OR_KILL;
        };
    }
}
