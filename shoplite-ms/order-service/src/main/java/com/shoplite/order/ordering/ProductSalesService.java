package com.shoplite.order.ordering;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class ProductSalesService {

    private final OrderItemRepository orderItemRepository;

    public ProductSalesService(OrderItemRepository orderItemRepository) {
        this.orderItemRepository = orderItemRepository;
    }

    public List<ProductSale> recentSales(Long productId){
        return orderItemRepository.findTop20ByProductIdOrderByIdDesc(productId).stream()
                .map(ProductSale::from)
                .toList();
    }
}
