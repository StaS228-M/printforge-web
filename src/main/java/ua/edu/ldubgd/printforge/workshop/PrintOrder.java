package ua.edu.ldubgd.printforge.workshop;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;

@Entity
@Table(name = "print_orders")
public class PrintOrder {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    Account owner;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    Material material;

    @Column(nullable = false, length = 100)
    String title;

    @Column(nullable = false, length = 1200)
    String description;

    Integer grams;

    @Column(precision = 12, scale = 2)
    BigDecimal price;

    @Column(length = 2048)
    String modelUrl;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    OrderStatus status = OrderStatus.PENDING;

    @Column(nullable = false)
    Instant createdAt;

    protected PrintOrder() {}

    PrintOrder(Account owner, Instant createdAt) {
        this.owner = owner;
        this.createdAt = createdAt;
    }
}
