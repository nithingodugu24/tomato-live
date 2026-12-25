package com.nithingodugu.tomatolive.worker;

import com.nithingodugu.tomatolive.service.DispatchService;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@ConditionalOnProperty(name = "tomato.worker", matchIfMissing = true)
@RequiredArgsConstructor
public class DispatchWorker {
    private final JdbcTemplate db;
    private final DispatchService dispatch;

    @Scheduled(fixedDelay = 200)
    public void processOrders() {
        var jobs = db.queryForList("select order_id from dispatch_queue where due_at<=? order by due_at limit 80",
                String.class, System.currentTimeMillis());
        for (String id : jobs) {
            try {
                dispatch.dispatch(id, jobs.size() >= 25);
            } catch (RuntimeException e) {
                log.error("Dispatch failed for {}", id, e);
                db.update("update dispatch_queue set due_at=? where order_id=? and due_at<=?",
                        System.currentTimeMillis() + 5000, id, System.currentTimeMillis());
            }
        }
    }
}
