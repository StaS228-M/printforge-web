package ua.edu.ldubgd.printforge.workshop;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.Optional;

interface JobRepository extends JpaRepository<PrintJob, Long> {
    @EntityGraph(attributePaths = "printer")
    Optional<PrintJob> findByOrderId(long orderId);

    boolean existsByOrderId(long orderId);

    boolean existsByPrinterIdAndFinishedAtIsNull(long printerId);

    @Query("select j.printer.id from PrintJob j where j.finishedAt is null")
    List<Long> findBusyPrinterIds();

    @Query("""
            select j from PrintJob j
            join fetch j.printer
            join fetch j.order
            where j.finishedAt is null and j.printer.id in :printerIds
            """)
    List<PrintJob> findActiveForPrinters(List<Long> printerIds);
}
