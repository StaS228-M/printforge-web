package ua.edu.ldubgd.printforge.workshop;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.Set;

@Entity
@Table(name = "materials")
public class Material {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    Long id;

    @Column(nullable = false, length = 80)
    String name;

    @Column(nullable = false)
    int stockGrams;

    @Column(nullable = false, precision = 10, scale = 2)
    BigDecimal pricePerKg;

    @Version
    @Column(nullable = false)
    long version;

    @ManyToMany
    @JoinTable(name = "printer_materials", joinColumns = @JoinColumn(name = "material_id"),
            inverseJoinColumns = @JoinColumn(name = "printer_id"))
    Set<Printer> printers = new HashSet<>();

    protected Material() {}

    Material(String name, int stockGrams, BigDecimal pricePerKg) {
        this.name = name;
        this.stockGrams = stockGrams;
        this.pricePerKg = pricePerKg;
    }

    public Long getId() { return id; }
    public String getName() { return name; }
    public int getStockGrams() { return stockGrams; }
    public BigDecimal getPricePerKg() { return pricePerKg; }
    public long getVersion() { return version; }
    public Set<Printer> getPrinters() { return printers; }

    public void consume(int grams) {
        stockGrams -= grams;
    }

    public void updateInventory(String name, int stockGrams, BigDecimal pricePerKg) {
        this.name = name;
        this.stockGrams = stockGrams;
        this.pricePerKg = pricePerKg;
    }
}
