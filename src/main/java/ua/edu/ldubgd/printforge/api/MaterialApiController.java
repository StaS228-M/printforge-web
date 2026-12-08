package ua.edu.ldubgd.printforge.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;
import ua.edu.ldubgd.printforge.workshop.CatalogService;

import java.net.URI;
import java.util.List;

import static ua.edu.ldubgd.printforge.workshop.WorkshopDtos.*;

@RestController
@RequestMapping(path = "/api/materials", produces = MediaType.APPLICATION_JSON_VALUE)
@Tag(name = "Матеріали")
class MaterialApiController {
    private final CatalogService catalog;

    MaterialApiController(CatalogService catalog) {
        this.catalog = catalog;
    }

    @GetMapping
    @Operation(summary = "Показати каталог матеріалів")
    List<MaterialView> list() {
        return catalog.materials();
    }

    @GetMapping("/{id}")
    @Operation(summary = "Показати матеріал за ідентифікатором")
    MaterialView find(@PathVariable long id) {
        return catalog.material(id);
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Додати матеріал. Доступно оператору")
    @ApiResponse(responseCode = "201", description = "Створено. Посилання в заголовку Location")
    ResponseEntity<MaterialView> create(@Valid @RequestBody MaterialInput input) {
        MaterialView material = catalog.createMaterial(input);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest().path("/{id}")
                .buildAndExpand(material.id()).toUri();
        return ResponseEntity.created(location).body(material);
    }

    @PutMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Оновити матеріал і сумісність. Доступно оператору")
    @ApiResponse(responseCode = "200", description = "Матеріал оновлено", useReturnTypeSchema = true)
    @ApiResponse(responseCode = "409", description = "Дані змінилися після читання або назва зайнята")
    MaterialView update(@PathVariable long id, @Valid @RequestBody MaterialInput input) {
        return catalog.updateMaterial(id, input);
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Видалити матеріал без замовлень. Доступно оператору")
    @ApiResponse(responseCode = "204", description = "Видалено")
    @ApiResponse(responseCode = "409", description = "На матеріал посилається замовлення")
    ResponseEntity<Void> delete(@PathVariable long id) {
        catalog.deleteMaterial(id);
        return ResponseEntity.noContent().build();
    }
}
