package com.example.parking_backend.order;

import com.example.parking_backend.common.ParkingException;
import com.example.parking_backend.security.AuthUser;
import jakarta.validation.Valid;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private static final int HISTORY_LIMIT = 100;

    private final OrderService orderService;
    private final OrderStatusSync statusSync;
    private final ParkingOrderRepository orders;

    public OrderController(OrderService orderService, OrderStatusSync statusSync, ParkingOrderRepository orders) {
        this.orderService = orderService;
        this.statusSync = statusSync;
        this.orders = orders;
    }

    /**
     * Nova kupovina parkinga: 201 sa {@code paymentPageUrl} na koji frontend preusmerava kupca,
     * ili 200 sa istom porudžbinom ako je već čeka plaćanje (dupli klik).
     */
    @PostMapping
    public ResponseEntity<OrderView> create(@AuthenticationPrincipal AuthUser user,
                                            @Valid @RequestBody CreateOrderRequest request) {
        OrderService.Created created = orderService.create(user.id(), request);
        return ResponseEntity.status(created.isNew() ? HttpStatus.CREATED : HttpStatus.OK).body(created.order());
    }

    /** Istorija plaćanja korisnika, najnovija prva. */
    @GetMapping
    @Transactional(readOnly = true)
    public List<OrderView> list(@AuthenticationPrincipal AuthUser user) {
        return orders.findByUserIdOrderByCreatedAtDesc(user.id(), PageRequest.of(0, HISTORY_LIMIT)).stream()
                .map(OrderView::from).toList();
    }

    /**
     * Status porudžbine za stranicu rezultata plaćanja. Ako ishod predugo nije stigao webhook-om,
     * prvo se proverava kod PSP-a.
     */
    @GetMapping("/{merchantOrderId}")
    public OrderView get(@AuthenticationPrincipal AuthUser user, @PathVariable String merchantOrderId) {
        ParkingOrder order = find(user, merchantOrderId);
        if (!order.getStatus().isFinal() || order.getStatus() == OrderStatus.REFUND_PENDING) {
            statusSync.checkIfDue(order);
            order = find(user, merchantOrderId);
        }
        return OrderView.from(order);
    }

    private ParkingOrder find(AuthUser user, String merchantOrderId) {
        return orders.findWithDetailsByMerchantOrderIdAndUserId(merchantOrderId, user.id())
                .orElseThrow(() -> ParkingException.notFound("Porudžbina ne postoji"));
    }
}
