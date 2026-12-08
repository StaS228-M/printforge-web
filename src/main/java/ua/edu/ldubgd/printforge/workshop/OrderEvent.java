package ua.edu.ldubgd.printforge.workshop;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.Instant;

@Entity
@Table(name = "order_events")
class OrderEvent {
    enum Kind {
        CREATED("Замовлення створено"),
        UPDATED("Замовлення оновлено"),
        STARTED("Друк розпочато"),
        COMPLETED("Друк завершено"),
        CANCELLED("Замовлення скасовано");

        final String title;

        Kind(String title) {
            this.title = title;
        }
    }

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    PrintOrder order;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    Kind kind;

    @Column(nullable = false, length = 300)
    String detail;

    @Column(nullable = false, length = 100)
    String actorName;

    @Column(nullable = false)
    Instant occurredAt;

    protected OrderEvent() {}

    OrderEvent(PrintOrder order, Kind kind, String detail, Account actor, Instant occurredAt) {
        this.order = order;
        this.kind = kind;
        this.detail = detail;
        this.actorName = actor.getDisplayName();
        this.occurredAt = occurredAt;
    }
}
