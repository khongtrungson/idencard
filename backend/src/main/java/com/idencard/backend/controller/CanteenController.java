package com.idencard.backend.controller;

import com.idencard.backend.domain.entity.CanteenItem;
import com.idencard.backend.repository.CanteenItemRepository;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/api")
public class CanteenController {

    private final CanteenItemRepository canteenItemRepository;

    public CanteenController(CanteenItemRepository canteenItemRepository) {
        this.canteenItemRepository = canteenItemRepository;
    }

    @GetMapping("/canteen/items")
    public List<CanteenItem> listItems() {
        return canteenItemRepository.findAll();
    }

    @PostMapping("/admin/canteen/items")
    @PreAuthorize("hasRole('ADMIN')")
    public CanteenItem createItem(@RequestBody CanteenItem item) {
        return canteenItemRepository.save(item);
    }

    @PutMapping("/admin/canteen/items/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public CanteenItem updateItem(@PathVariable Long id, @RequestBody CanteenItem updated) {
        CanteenItem existing = canteenItemRepository.findById(id)
                .orElseThrow(() -> new IllegalArgumentException("Không tìm thấy mặt hàng"));
        existing.setCode(updated.getCode());
        existing.setName(updated.getName());
        existing.setCategory(updated.getCategory());
        existing.setPrice(updated.getPrice());
        existing.setAvailable(updated.isAvailable());
        return canteenItemRepository.save(existing);
    }

    @DeleteMapping("/admin/canteen/items/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public void deleteItem(@PathVariable Long id) {
        canteenItemRepository.deleteById(id);
    }
}
