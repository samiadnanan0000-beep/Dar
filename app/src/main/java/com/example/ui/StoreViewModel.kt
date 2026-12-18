package com.example.ui

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.CartItem
import com.example.data.Order
import com.example.data.Product
import com.example.data.PromotionAd
import com.example.data.StoreCategory
import com.example.data.StoreRepository
import com.example.data.UiState
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class SortOption(val labelAr: String) {
    FEATURED("الأكثر تميزاً"),
    PRICE_LOW("الأقل سعراً"),
    PRICE_HIGH("الأعلى سعراً"),
    DISCOUNT("الأعلى خصماً")
}

class StoreViewModel(
    private val repository: StoreRepository,
    val currentUserId: String
) : ViewModel() {

    val productsState: StateFlow<UiState<List<Product>>> =
        repository.observeActiveProducts()
            .map<List<Product>, UiState<List<Product>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Error observing products", root)
                emit(UiState.Error(toArabicErrorMessage(root)))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val adsState: StateFlow<UiState<List<PromotionAd>>> =
        repository.observeActiveAds()
            .map<List<PromotionAd>, UiState<List<PromotionAd>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Error observing ads", root)
                emit(UiState.Error(toArabicErrorMessage(root)))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    val ordersState: StateFlow<UiState<List<Order>>> =
        repository.observeUserOrders(currentUserId)
            .map<List<Order>, UiState<List<Order>>> { UiState.Success(it) }
            .catch { error ->
                val firestoreError = generateSequence(error) { it.cause }
                    .filterIsInstance<FirebaseFirestoreException>()
                    .firstOrNull()
                if (firestoreError == null && error is CancellationException) throw error
                val root = firestoreError ?: error
                Log.w(TAG, "Error observing orders", root)
                emit(UiState.Error(toArabicErrorMessage(root)))
            }
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS),
                initialValue = UiState.Loading
            )

    private val _selectedCategory = MutableStateFlow(StoreCategory.ALL)
    val selectedCategory: StateFlow<StoreCategory> = _selectedCategory.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _sortOption = MutableStateFlow(SortOption.FEATURED)
    val sortOption: StateFlow<SortOption> = _sortOption.asStateFlow()

    private val _cartItems = MutableStateFlow<List<CartItem>>(emptyList())
    val cartItems: StateFlow<List<CartItem>> = _cartItems.asStateFlow()

    private val _isSubmittingOrder = MutableStateFlow(false)
    val isSubmittingOrder: StateFlow<Boolean> = _isSubmittingOrder.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 4)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    val cartTotalCount: StateFlow<Int> = _cartItems
        .map { items -> items.sumOf { it.quantity } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), 0)

    val cartTotalAmount: StateFlow<Double> = _cartItems
        .map { items -> items.sumOf { it.lineTotal } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), 0.0)

    fun selectCategory(category: StoreCategory) {
        _selectedCategory.value = category
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun selectSortOption(option: SortOption) {
        _sortOption.value = option
    }

    fun addToCart(product: Product, size: String, quantity: Int) {
        if (product.stockQuantity <= 0) {
            emitMessage("نفدت الكمية من هذا الصنف حالياً.")
            return
        }
        val cleanSize = size.ifBlank { product.sizes.firstOrNull() ?: "مقاس واحد" }
        val maxStock = product.stockQuantity.toInt()
        _cartItems.update { current ->
            val key = "${product.id}_$cleanSize"
            val alreadyInCartForProduct = current
                .filter { it.product.id == product.id }
                .sumOf { it.quantity }
            val existing = current.firstOrNull { it.lineKey == key }
            val availableToAdd = maxStock - alreadyInCartForProduct
            if (availableToAdd <= 0) {
                emitMessage("وصلت للحد الأقصى المتوفر من «${product.name}» ($maxStock قطعة).")
                return@update current
            }
            val added = quantity.coerceIn(1, availableToAdd)
            emitMessage("تمت إضافة «${product.name}» إلى السلة.")
            if (existing != null) {
                current.map {
                    if (it.lineKey == key) it.copy(product = product, quantity = it.quantity + added)
                    else it
                }
            } else {
                current + CartItem(product = product, selectedSize = cleanSize, quantity = added)
            }
        }
    }

    fun updateCartItemQuantity(lineKey: String, delta: Int) {
        _cartItems.update { current ->
            val target = current.firstOrNull { it.lineKey == lineKey } ?: return@update current
            val newQty = target.quantity + delta
            if (newQty <= 0) {
                current.filterNot { it.lineKey == lineKey }
            } else {
                val otherQtySameProduct = current
                    .filter { it.product.id == target.product.id && it.lineKey != lineKey }
                    .sumOf { it.quantity }
                val maxAllowed = (target.product.stockQuantity.toInt() - otherQtySameProduct).coerceAtLeast(0)
                if (newQty > maxAllowed) {
                    emitMessage("المتوفر في المخزون ${target.product.stockQuantity} قطعة فقط.")
                    current
                } else {
                    current.map {
                        if (it.lineKey == lineKey) it.copy(quantity = newQty) else it
                    }
                }
            }
        }
    }

    fun removeCartItem(lineKey: String) {
        _cartItems.update { current -> current.filterNot { it.lineKey == lineKey } }
    }

    fun submitOrder(
        customerName: String,
        phone: String,
        address: String,
        notes: String?,
        onSuccess: () -> Unit
    ) {
        if (_isSubmittingOrder.value) return
        val itemsSnapshot = _cartItems.value
        if (itemsSnapshot.isEmpty()) {
            emitMessage("سلة المشتريات فارغة.")
            return
        }
        viewModelScope.launch {
            _isSubmittingOrder.value = true
            val result = repository.placeOrder(customerName, phone, address, notes, itemsSnapshot)
            _isSubmittingOrder.value = false
            result.onSuccess {
                _cartItems.value = emptyList()
                emitMessage("تم تأكيد طلبك بنجاح! يمكنك متابعته من تبويب طلباتي.")
                onSuccess()
            }.onFailure { error ->
                emitMessage(error.message ?: "تعذر إتمام الطلب، يرجى المحاولة مرة أخرى.")
            }
        }
    }

    fun cancelOrder(orderId: String) {
        viewModelScope.launch {
            repository.cancelOrder(orderId)
                .onSuccess { emitMessage("تم إلغاء الطلب بنجاح.") }
                .onFailure { error ->
                    emitMessage(error.message ?: "تعذر إلغاء الطلب.")
                }
        }
    }

    private fun emitMessage(message: String) {
        _messages.tryEmit(message)
    }

    private fun toArabicErrorMessage(error: Throwable): String {
        val raw = error.message.orEmpty()
        return when {
            raw.contains("PERMISSION_DENIED", ignoreCase = true) ->
                "تعذر الوصول إلى بيانات المتجر. يرجى التحقق من اتصال الحساب."
            raw.contains("UNAVAILABLE", ignoreCase = true) ->
                "لا يوجد اتصال بالإنترنت حالياً. يرجى المحاولة لاحقاً."
            raw.contains("Quota exceeded", ignoreCase = true) ->
                "تم تجاوز الحد اليومي المجاني للقاعدة. يرجى المحاولة غداً."
            else -> "حدث خطأ أثناء تحميل بيانات المتجر."
        }
    }

    private companion object {
        const val TAG = "StoreVM"
        const val STOP_TIMEOUT_MILLIS = 5000L
    }
}
