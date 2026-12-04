package com.shoplite.product;

import com.shoplite.pricing.ConvertedAmount;
import com.shoplite.pricing.CurrencyConversionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

@Service
@Transactional(readOnly = true)
public class ProductService {

    private static final Logger log = LoggerFactory.getLogger(ProductService.class);

    private static final String BASE_CURRENCY = "USD";
    private final ProductRepository productRepository;
    private final ProductStatsQuery productStatsQuery;
    private final CurrencyConversionService currencyConversionService;

    public ProductService(ProductRepository productRepository,
                          ProductStatsQuery productStatsQuery,
                          CurrencyConversionService currencyConversionService) {
        this.productRepository = productRepository;
        this.productStatsQuery = productStatsQuery;
        this.currencyConversionService = currencyConversionService;
    }

    public ConvertedAmount getPriceIn(Long id, String currency) {
        Product product = getProduct(id);
        return currencyConversionService.convert(product.getPrice(), BASE_CURRENCY, currency);
    }

    public List<Product> searchProducts(String name, BigDecimal maxPrice) {
        log.info("Searching products name={} maxPrice={}", name, maxPrice);
        return productRepository.findAll().stream()
                .filter(p -> name == null
                        || (p.getName() != null && p.getName().toLowerCase().contains(name.toLowerCase())))
                .filter(p -> maxPrice == null || p.getPrice().compareTo(maxPrice) <= 0)
                .toList();
    }

    public List<ProductLookup> lookupProducts(String name) {
        return productRepository.findTop10ByNameContainingIgnoreCaseOrderByName(name);
    }

    public Product getProduct(Long id) {
        log.debug("Fetching product {}", id);
        return productRepository.findById(id)
                .orElseThrow(() -> new ProductNotFoundException(id));
    }

    @Transactional
    public Product createProduct(CreateProductRequest request) {
        Product saved = productRepository.save(new Product(request.name(), request.price()));
        log.info("Created product {}", saved.getId());
        return saved;
    }

    @Transactional
    public List<Product> createProducts(List<CreateProductRequest> requests) {
        List<Product> saved = productRepository.saveAll(requests.stream()
                .map(request -> new Product(request.name(), request.price()))
                .toList());
        log.info("Imported {} products", saved.size());
        return saved;
    }

    @Transactional
    public Optional<Product> replaceProduct(Long id, UpdateProductRequest request) {
        return productRepository.findById(id)
                .map(product -> {
                    product.update(request.name(), request.price());
                    log.info("Replaced product {}", id);
                    return product;
                });
    }

    @Transactional
    public Optional<Product> patchProduct(Long id, PatchProductRequest request) {
        return productRepository.findById(id)
                .map(product -> {
                    product.update(
                            request.name() != null ? request.name() : product.getName(),
                            request.price() != null ? request.price() : product.getPrice());
                    log.info("Patched product {}", id);
                    return product;
                });
    }

    @Transactional
    public List<Product> updatePrices(List<PriceChange> changes) {
        List<Product> repriced = changes.stream()
                .map(change -> {
                    Product product = getProduct(change.productId());
                    product.changePrice(change.price());
                    return product;
                }).distinct()
                .toList();
        productRepository.flush();
        ProductCatalogStats stats = productStatsQuery.catalogStats();
        log.info("Repriced {} products, catalog average price now {}", repriced.size(), stats.averagePrice());
        return repriced;
    }

    @Transactional
    public void deleteProduct(Long id) {
        if (!productRepository.existsById(id)) {
            throw new ProductNotFoundException(id);
        }
        productRepository.deleteById(id);
        log.info("Deleted product {}", id);
    }
}