package com.shoplite.product;

import com.shoplite.pricing.ConvertedAmount;
import com.shoplite.pricing.CurrencyConversionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

@Service
public class ProductService {

    private static final Logger log = LoggerFactory.getLogger(ProductService.class);

    private static final String BASE_CURRENCY = "USD";
    private final ProductRepository productRepository;
    private final CurrencyConversionService currencyConversionService;

    public ProductService(ProductRepository productRepository,
                          CurrencyConversionService currencyConversionService) {
        this.productRepository = productRepository;
        this.currencyConversionService = currencyConversionService;
    }

    public ConvertedAmount getPriceIn(Long id, String currency) {
        Product product = getProduct(id);
        return currencyConversionService.convert(product.price(), BASE_CURRENCY, currency);
    }

    public List<Product> searchProducts(String name, BigDecimal maxPrice) {
        log.info("Searching products name={} maxPrice={}", name, maxPrice);
        return productRepository.findAll().stream()
                .filter(p -> name == null
                        || (p.name() != null && p.name().toLowerCase().contains(name.toLowerCase())))
                .filter(p -> maxPrice == null || p.price().compareTo(maxPrice) <= 0)
                .toList();
    }

    public Product getProduct(Long id) {
        log.debug("Fetching product {}", id);
        return productRepository.findById(id)
                .orElseThrow(() -> new ProductNotFoundException(id));
    }

    public Product createProduct(CreateProductRequest request) {
        Product saved = productRepository.save(new Product(null, request.name(), request.price(), null));
        log.info("Created product {}", saved.id());
        return saved;
    }

    public Optional<Product> replaceProduct(Long id, UpdateProductRequest request) {
        return productRepository.findById(id)
                .map(existing -> {
                    Product replaced = productRepository.save(
                            new Product(id, request.name(), request.price(), existing.costPrice()));
                    log.info("Replaced product {}", id);
                    return replaced;
                });
    }

    public Optional<Product> patchProduct(Long id, PatchProductRequest request) {
        return productRepository.findById(id)
                .map(existing -> {
                    Product patched = productRepository.save(new Product(
                            id,
                            request.name() != null ? request.name() : existing.name(),
                            request.price() != null ? request.price() : existing.price(),
                            existing.costPrice()));
                    log.info("Patched product {}", id);
                    return patched;
                });
    }

    public void deleteProduct(Long id) {
        if (!productRepository.deleteById(id)) {
            throw new ProductNotFoundException(id);
        }
        log.info("Deleted product {}", id);
    }
}