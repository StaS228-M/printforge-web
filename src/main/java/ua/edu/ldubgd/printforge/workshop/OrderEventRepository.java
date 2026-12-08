package ua.edu.ldubgd.printforge.workshop;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

interface OrderEventRepository extends JpaRepository<OrderEvent, Long> {
    List<OrderEvent> findByOrderIdOrderByOccurredAtAscIdAsc(long orderId);
}
