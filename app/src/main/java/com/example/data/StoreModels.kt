package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import kotlin.math.roundToInt

enum class StoreCategory(val key: String, val labelAr: String) {
    ALL("all", "الكل"),
    WOMEN("women", "نسائي"),
    MEN("men", "رجالي"),
    BAGS("bags", "حقائب"),
    ACCESSORIES("accessories", "إكسسوارات");

    companion object {
        fun fromKey(raw: String): StoreCategory =
            entries.firstOrNull { it.key == raw } ?: WOMEN
    }
}

enum class OrderStatus(val key: String, val labelAr: String, val stepIndex: Int) {
    PENDING("pending", "قيد المراجعة", 0),
    PREPARING("preparing", "قيد التجهيز", 1),
    SHIPPED("shipped", "تم الشحن", 2),
    DELIVERED("delivered", "تم التوصيل", 3),
    CANCELLED("cancelled", "ملغي", -1);

    companion object {
        fun fromKey(raw: String): OrderStatus =
            entries.firstOrNull { it.key == raw } ?: PENDING
    }
}

enum class BannerStyle(val key: String) {
    SAGE("sage"),
    TERRACOTTA("terracotta"),
    SAND("sand"),
    CHARCOAL("charcoal");

    companion object {
        fun fromKey(raw: String): BannerStyle =
            entries.firstOrNull { it.key == raw } ?: SAGE
    }
}

@Keep
@IgnoreExtraProperties
data class Product(
    @DocumentId val id: String = "",
    val name: String = "",
    val description: String = "",
    val category: String = StoreCategory.WOMEN.key,
    val price: Double = 0.0,
    val discountPercent: Long = 0L,
    val stockQuantity: Long = 0L,
    val sizes: List<String> = emptyList(),
    val imageKey: String = "women_fashion",
    val customImageUri: String? = null,
    val featured: Boolean = false,
    val active: Boolean = true,
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val discountedPrice: Double
        get() = if (discountPercent in 1..90) {
            (price * (100 - discountPercent) / 100.0).roundToInt().toDouble()
        } else {
            price
        }

    val hasDiscount: Boolean
        get() = discountPercent in 1..90

    val categoryEnum: StoreCategory
        get() = StoreCategory.fromKey(category)
}

@Keep
@IgnoreExtraProperties
data class PromotionAd(
    @DocumentId val id: String = "",
    val title: String = "",
    val subtitle: String = "",
    val badgeText: String = "",
    val discountPercent: Long = 0L,
    val targetCategory: String = StoreCategory.ALL.key,
    val bannerStyle: String = BannerStyle.SAGE.key,
    val active: Boolean = true,
    val createdBy: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val styleEnum: BannerStyle
        get() = BannerStyle.fromKey(bannerStyle)

    val categoryEnum: StoreCategory
        get() = StoreCategory.fromKey(targetCategory)
}

@Keep
@IgnoreExtraProperties
data class OrderItem(
    val productId: String = "",
    val productName: String = "",
    val size: String = "",
    val quantity: Long = 1L,
    val unitPrice: Double = 0.0,
    val imageKey: String = "women_fashion"
) {
    fun toMap(): Map<String, Any> = mapOf(
        "productId" to productId,
        "productName" to productName,
        "size" to size,
        "quantity" to quantity,
        "unitPrice" to unitPrice,
        "imageKey" to imageKey
    )
}

@Keep
@IgnoreExtraProperties
data class Order(
    @DocumentId val id: String = "",
    val userId: String = "",
    val customerName: String = "",
    val phone: String = "",
    val address: String = "",
    val notes: String? = null,
    val items: List<OrderItem> = emptyList(),
    val totalAmount: Double = 0.0,
    val status: String = OrderStatus.PENDING.key,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    val statusEnum: OrderStatus
        get() = OrderStatus.fromKey(status)
}

data class CartItem(
    val product: Product,
    val selectedSize: String,
    val quantity: Int
) {
    val lineKey: String get() = "${product.id}_$selectedSize"
    val lineTotal: Double get() = product.discountedPrice * quantity
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Error(val message: String) : UiState<Nothing>
}
