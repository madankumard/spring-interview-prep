package com.shoplite.product.catalog;

import com.shoplite.product.monitoring.LogExecutionTime;
import com.shoplite.product.pricing.ConvertedAmount;
import com.shoplite.product.pricing.CurrencyConversionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.PredicateSpecification;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

import static com.shoplite.product.config.CacheConfig.PRODUCTS_CACHE;
import static com.shoplite.product.catalog.ProductSpecifications.inStock;
import static com.shoplite.product.catalog.ProductSpecifications.nameContains;
import static com.shoplite.product.catalog.ProductSpecifications.priceAtLeast;
import static com.shoplite.product.catalog.ProductSpecifications.priceAtMost;

@Service
@Transactional(readOnly = true)
public class ProductService {

    private static final Logger log = LoggerFactory.getLogger(ProductService.class);

    private static final String BASE_CURRENCY = "USD";
    private final ProductRepository productRepository;
    private final ProductStatsQuery productStatsQuery;
    private final CurrencyConversionService currencyConversionService;
    private final Cache productsCache;

    public ProductService(ProductRepository productRepository,
                          ProductStatsQuery productStatsQuery,
                          CurrencyConversionService currencyConversionService,
                          CacheManager cacheManager) {
        this.productRepository = productRepository;
        this.productStatsQuery = productStatsQuery;
        this.currencyConversionService = currencyConversionService;
        this.productsCache = Objects.requireNonNull(cacheManager.getCache(PRODUCTS_CACHE));
    }

    @LogExecutionTime(warnAboveMs = 300)
    public ConvertedAmount getPriceIn(Long id, String currency) {
        Product product = getProduct(id);
        return currencyConversionService.convert(product.getPrice(), BASE_CURRENCY, currency);
    }

    @LogExecutionTime(warnAboveMs = 100)
    public List<Product> searchProducts(String name, BigDecimal minPrice, BigDecimal maxPrice, Boolean inStockOnly) {
        log.info("Searching products name={} minPrice={} maxPrice={} inStock={}", name, minPrice, maxPrice, inStockOnly);
        PredicateSpecification<Product> filters = PredicateSpecification.allOf(
                nameContains(name),
                priceAtLeast(minPrice),
                priceAtMost(maxPrice),
                inStock(inStockOnly));

        return productRepository.findAll(Specification.where(filters), Sort.by("name"));
    }

    public List<ProductLookup> lookupProducts(String name) {
        return productRepository.findTop10ByNameContainingIgnoreCaseOrderByName(name);
    }

    // cache-aside: Redis hit -> no SQL; miss -> load from the DB and store for spring.cache.redis.time-to-live
    @Cacheable(cacheNames = PRODUCTS_CACHE, key = "#id")
    public ProductDetails getProductDetails(Long id) {
        log.info("Cache miss: loading product {} from the database", id);
        return ProductDetails.from(getProduct(id));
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
    @CacheEvict(cacheNames = PRODUCTS_CACHE, key = "#id")
    public Optional<Product> replaceProduct(Long id, UpdateProductRequest request) {
        return productRepository.findById(id)
                .map(product -> {
                    if (!product.getVersion().equals(request.version())) {
                        throw new ObjectOptimisticLockingFailureException(Product.class, id);
                    }
                    product.update(request.name(), request.price());
                    log.info("Replaced product {} (version {})", id, request.version());
                    return product;
                });
    }

    /**
     * Reserves stock for all lines of one order in ONE local transaction: either every line is
     * decremented or none is (OutOfStockException / ProductNotFoundException roll everything back).
     * Rows are locked in id order so two concurrent orders can't deadlock each other.
     */
    @Transactional
    public List<ReservedProduct> reserveStock(List<StockReservationRequest.Line> lines) {
        Map<Long, Integer> quantityByProduct = lines.stream()
                .collect(Collectors.toMap(StockReservationRequest.Line::productId,
                        StockReservationRequest.Line::quantity, Integer::sum, TreeMap::new));

        List<ReservedProduct> reserved = new ArrayList<>();
        quantityByProduct.forEach((productId, quantity) -> {
            Product product = productRepository.findForUpdateById(productId)
                    .orElseThrow(() -> new ProductNotFoundException(productId));
            product.reserveStock(quantity);
            reserved.add(ReservedProduct.from(product));
        });
        // several products per call, so evict them one by one (deferred until commit: the cache is transaction-aware)
        quantityByProduct.keySet().forEach(productsCache::evict);
        log.info("Reserved stock {}", quantityByProduct);
        return reserved;
    }

    @Transactional
    @CacheEvict(cacheNames = PRODUCTS_CACHE, key = "#id")
    public Product restock(Long id, int quantity) {
        Product product = productRepository.findById(id)
                .orElseThrow(() -> new ProductNotFoundException(id));
        product.restock(quantity);
        log.info("Restocked product {} by {}", id, quantity);
        return product;
    }

    @Transactional
    @CacheEvict(cacheNames = PRODUCTS_CACHE, key = "#id")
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
        Set<Long> ids = changes.stream()
                .map(PriceChange::productId)
                .collect(Collectors.toSet());
        Map<Long, Product> productsById = productRepository.findAllById(ids).stream()
                .collect(Collectors.toMap(Product::getId, Function.identity()));

        for(PriceChange change : changes) {
            Product product = productsById.get(change.productId());
            if (product == null) {
                throw new ProductNotFoundException(change.productId());
            }
            product.changePrice(change.price());
        }

        ids.forEach(productsCache::evict);
        productRepository.flush();
        ProductCatalogStats stats = productStatsQuery.catalogStats();
        log.info("Repriced {} products, catalog average price now {}", productsById.size(), stats.averagePrice());
        return changes.stream()
                .map(change -> productsById.get(change.productId()))
                .distinct()
                .toList();
    }

    @Transactional
    @CacheEvict(cacheNames = PRODUCTS_CACHE, allEntries = true)   // bulk UPDATE: we don't know which ids changed
    public PriceAdjustmentResponse adjustPrice(PriceAdjustmentRequest request) {
        BigDecimal factor = BigDecimal.ONE.add(request.percent().movePointLeft(2));
        int updated = productRepository.adjustPrices(request.nameContains(), factor);
        ProductCatalogStats stats = productStatsQuery.catalogStats();
        log.info("Adjusted {} prices by {}%, catalog average price now {}",
                updated, request.percent(), stats.averagePrice());
        return new PriceAdjustmentResponse(updated, stats.averagePrice());
    }

    @Transactional
    @CacheEvict(cacheNames = PRODUCTS_CACHE, key = "#id")
    public void deleteProduct(Long id) {
        if (!productRepository.existsById(id)) {
            throw new ProductNotFoundException(id);
        }
        productRepository.deleteById(id);
        log.info("Deleted product {}", id);
    }
}