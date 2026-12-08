package ua.edu.ldubgd.printforge.workshop;

import jakarta.persistence.*;

@Entity
@Table(name = "printers")
public class Printer {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @Column(nullable = false, unique = true, length = 80)
    String name;

    protected Printer() {}

    Printer(String name) {
        this.name = name;
    }

    public Long getId() { return id; }
    public String getName() { return name; }
}
