package ua.edu.ldubgd.printforge.workshop;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "print_jobs")
public class PrintJob {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, unique = true)
    PrintOrder order;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    Printer printer;

    @Column(nullable = false)
    Instant startedAt;

    Instant finishedAt;

    protected PrintJob() {}

    PrintJob(PrintOrder order, Printer printer, Instant startedAt) {
        this.order = order;
        this.printer = printer;
        this.startedAt = startedAt;
    }
}
