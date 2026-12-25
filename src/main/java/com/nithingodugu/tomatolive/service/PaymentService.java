package com.nithingodugu.tomatolive.service;

import org.springframework.context.ApplicationEventPublisher;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import static org.springframework.http.HttpStatus.CONFLICT;

@Service
@RequiredArgsConstructor
public class PaymentService {
    private final JdbcTemplate db;
    private final OrderService orders;
    private final ApplicationEventPublisher events;

    @Transactional
    public void pay(String eventId, String id, BigDecimal amount) {
        var order = orders.find(id, true);
        if (order.paid() || !order.status().equals("PLACED"))
            throw new ResponseStatusException(CONFLICT, "Order is not awaiting payment");
        if (order.total().compareTo(amount) != 0)
            throw new ResponseStatusException(CONFLICT, "Amount does not match order total");
        long now = System.currentTimeMillis();
        try {
            db.update("insert into payments(event_id,order_id,amount,paid_at) values (?,?,?,?)",
                    eventId, id, amount, now);
        } catch (DuplicateKeyException ex) {
            throw new ResponseStatusException(CONFLICT, "Payment already processed");
        }
        db.update("update orders set paid=true, updated_at=? where id=?", now, id);
        events.publishEvent(orders.find(id, false));
    }
}
