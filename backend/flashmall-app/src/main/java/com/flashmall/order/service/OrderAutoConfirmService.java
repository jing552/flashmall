package com.flashmall.order.service;

import com.flashmall.order.entity.OrderSubOrder;
import com.flashmall.order.mapper.OrderSubOrderMapper;
import java.time.LocalDateTime;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class OrderAutoConfirmService {

    private static final int BATCH_SIZE = 100;

    private final OrderSubOrderMapper orderSubOrderMapper;
    private final OrderService orderService;

    public OrderAutoConfirmService(OrderSubOrderMapper orderSubOrderMapper, OrderService orderService) {
        this.orderSubOrderMapper = orderSubOrderMapper;
        this.orderService = orderService;
    }

    public int autoConfirmOverdueSubOrders(LocalDateTime cutoff) {
        List<OrderSubOrder> overdue = orderSubOrderMapper.selectShippedBefore(cutoff, BATCH_SIZE);
        int confirmed = 0;
        for (OrderSubOrder subOrder : overdue) {
            if (orderService.autoConfirmSubOrder(subOrder.getId(), cutoff)) {
                confirmed++;
            }
        }
        return confirmed;
    }
}
