package ru.yandex.practicum.product.service;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import ru.yandex.practicum.product.dto.CategoryDto;
import ru.yandex.practicum.product.dto.CreateCategoryRequest;
import ru.yandex.practicum.product.dto.CreateProductRequest;
import ru.yandex.practicum.product.dto.ProductDto;
import ru.yandex.practicum.product.dto.UpdateProductRequest;
import ru.yandex.practicum.product.entity.Category;
import ru.yandex.practicum.product.entity.Product;
import ru.yandex.practicum.product.exception.NotFoundException;
import ru.yandex.practicum.product.repository.CategoryRepository;
import ru.yandex.practicum.product.repository.ProductRepository;

import java.util.List;

@Service
@Transactional(readOnly = true)
public class CatalogService {

    private final CategoryRepository categories;
    private final ProductRepository products;

    public CatalogService(CategoryRepository categories, ProductRepository products) {
        this.categories = categories;
        this.products = products;
    }

    public List<CategoryDto> categories() {
        return categories.findAll().stream().map(CatalogService::toDto).toList();
    }

    public CategoryDto category(Long id) {
        return toDto(requireCategory(id));
    }

    @Transactional
    public CategoryDto createCategory(CreateCategoryRequest request) {
        Category category = new Category(request.name(), request.description());
        return toDto(categories.save(category));
    }

    public List<ProductDto> products() {
        return products.findByActiveTrueOrderById().stream().map(CatalogService::toDto).toList();
    }

    public ProductDto product(Long id) {
        return toDto(requireProduct(id));
    }

    public List<ProductDto> byCategory(Long categoryId) {
        requireCategory(categoryId);
        return products.findByCategoryIdAndActiveTrueOrderById(categoryId).stream()
                .map(CatalogService::toDto)
                .toList();
    }

    public List<ProductDto> search(String query) {
        return products.findByNameContainingIgnoreCaseAndActiveTrueOrderById(query).stream()
                .map(CatalogService::toDto)
                .toList();
    }

    @Transactional
    public ProductDto createProduct(CreateProductRequest request) {
        Category category = request.categoryId() == null ? null : requireCategory(request.categoryId());
        Product product = new Product(
                request.name(),
                request.description(),
                request.price(),
                category,
                request.imageUrl()
        );
        return toDto(products.save(product));
    }

    @Transactional
    public ProductDto updateProduct(Long id, UpdateProductRequest request) {
        if (request.name() != null && request.name().isBlank()) {
            throw new IllegalArgumentException("Название товара обязательно");
        }
        Product product = requireProduct(id);
        Category category = request.categoryId() == null ? null : requireCategory(request.categoryId());
        product.update(
                request.name(),
                request.description(),
                request.price(),
                category,
                request.imageUrl(),
                request.active()
        );
        return toDto(product);
    }

    private Category requireCategory(Long id) {
        return categories.findById(id)
                .orElseThrow(() -> new NotFoundException("Категория не найдена: " + id));
    }

    private Product requireProduct(Long id) {
        return products.findById(id)
                .orElseThrow(() -> new NotFoundException("Товар не найден: " + id));
    }

    private static CategoryDto toDto(Category category) {
        return new CategoryDto(category.getId(), category.getName(), category.getDescription());
    }

    private static ProductDto toDto(Product product) {
        Category category = product.getCategory();
        return new ProductDto(
                product.getId(),
                product.getName(),
                product.getDescription(),
                product.getPrice(),
                category == null ? null : toDto(category),
                product.getImageUrl(),
                product.isActive()
        );
    }
}
