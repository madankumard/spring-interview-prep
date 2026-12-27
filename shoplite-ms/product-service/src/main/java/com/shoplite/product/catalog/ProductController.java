package com.shoplite.product.catalog;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping(path = "/api/products",
        produces = {MediaType.APPLICATION_JSON_VALUE, MediaType.APPLICATION_XML_VALUE})
public class ProductController {

    private final ProductService productService;
    private final StockReservationService reservations;

    public ProductController(ProductService productService, StockReservationService reservations) {
        this.productService = productService;
        this.reservations = reservations;
    }

    @GetMapping("/{id}/price")
    public ProductPriceResponse price(@PathVariable Long id,
                                      @RequestParam
                                      @Pattern(regexp = "[A-Z]{3}", message = "must be 3-letter ISO currency code")
                                      String currency) {
        return ProductPriceResponse.of(id, productService.getPriceIn(id, currency));
    }

    @GetMapping
    public List<ProductResponse> list(@RequestParam(required = false) String name,
                                      @RequestParam(required = false) @PositiveOrZero BigDecimal minPrice,
                                      @RequestParam(required = false) @PositiveOrZero BigDecimal maxPrice,
                                      @RequestParam(required = false) Boolean inStock) {
        return productService.searchProducts(name, minPrice, maxPrice, inStock).stream()
                .map(ProductResponse::from)
                .toList();
    }

    @GetMapping("/lookup")
    public List<ProductLookup> lookup(@RequestParam @NotBlank String name){
        return productService.lookupProducts(name);
    }

    @GetMapping(path = "/{id}", version = "1")
    public ProductResponse get(@PathVariable Long id) {
        return ProductResponse.from(productService.getProductDetails(id));
    }

    @GetMapping(path = "/{id}", version = "2")
    public ProductResponseV2 getV2(@PathVariable Long id) {
        return ProductResponseV2.from(productService.getProductDetails(id));
    }

    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ProductResponse> create(@Valid @RequestBody CreateProductRequest request) {
        Product created = productService.createProduct(request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(created.getId())
                .toUri();
        return ResponseEntity.created(location).body(ProductResponse.from(created));
    }

    @PostMapping(path = "/batch", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public List<ProductResponse> createBatch(@Valid @RequestBody CreateProductsRequest request) {
        return productService.createProducts(request.products()).stream()
                .map(ProductResponse::from)
                .toList();
    }

    @PutMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ProductResponse> replace(@PathVariable Long id,
                                                   @Valid @RequestBody UpdateProductRequest request) {
        return productService.replaceProduct(id, request)
                .map(ProductResponse::from)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PatchMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ProductResponse> patch(@PathVariable Long id,
                                                 @Valid @RequestBody PatchProductRequest request) {
        return productService.patchProduct(id, request)
                .map(ProductResponse::from)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    // called by order-service when an order is placed (token relayed from the customer: needs order:create)
    @PostMapping(path = "/reservations", consumes = MediaType.APPLICATION_JSON_VALUE)
    public List<ReservedProduct> reserve(@Valid @RequestBody StockReservationRequest request) {
        try {
            return reservations.reserve(request.reservationId(), request.items());
        } catch (DataIntegrityViolationException ex) {
            // a concurrent call with the same id committed first (order-service retried while the first call
            // was still running): the primary key rejected this insert and rolled it back, stock included.
            // Run it once more: it now finds that reservation and returns it.
            return reservations.reserve(request.reservationId(), request.items());
        }
    }

    // Saga compensation from order-service: puts the reserved stock back (204 also when it was already released)
    @DeleteMapping("/reservations/{reservationId}")
    public ResponseEntity<Void> release(@PathVariable UUID reservationId) {
        return reservations.release(reservationId)
                ? ResponseEntity.noContent().build()
                : ResponseEntity.notFound().build();
    }

    @PostMapping(path = "/{id}/restock", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ProductResponse restock(@PathVariable Long id, @Valid @RequestBody RestockRequest request) {
        return ProductResponse.from(productService.restock(id, request.quantity()));
    }

    @PatchMapping(path = "/prices", consumes = MediaType.APPLICATION_JSON_VALUE)
    public List<ProductResponse> updatePrices(@Valid @RequestBody BulkPriceUpdateRequest request) {
        return productService.updatePrices(request.changes()).stream()
                .map(ProductResponse::from)
                .toList();
    }

    @PatchMapping(path = "/prices/adjust", consumes = MediaType.APPLICATION_JSON_VALUE)
    public PriceAdjustmentResponse adjustPrices(@Valid @RequestBody PriceAdjustmentRequest request) {
        return productService.adjustPrice(request);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@PathVariable Long id) {
        productService.deleteProduct(id);
    }
}