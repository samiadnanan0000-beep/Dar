package com.example.data

import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.Firebase
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

class StoreRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    private fun requireUserId(): String =
        auth.currentUser?.uid
            ?: throw IllegalStateException("يرجى تسجيل الدخول بحساب Google أولاً.")

    fun observeActiveProducts(): Flow<List<Product>> = flow {
        val uid = requireUserId()
        val path = "products"
        emitAll(
            db.collection(path)
                .whereEqualTo("active", true)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Product::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedWith(
                        compareByDescending<Product> { it.featured }
                            .thenByDescending { it.createdAt ?: Timestamp(0, 0) }
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeActiveAds(): Flow<List<PromotionAd>> = flow {
        val uid = requireUserId()
        val path = "ads"
        emitAll(
            db.collection(path)
                .whereEqualTo("active", true)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        PromotionAd::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeUserOrders(userId: String): Flow<List<Order>> = flow {
        val path = "orders"
        emitAll(
            db.collection(path)
                .whereEqualTo("userId", userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        Order::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt ?: Timestamp(0, 0) }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun placeOrder(
        customerName: String,
        phone: String,
        address: String,
        notes: String?,
        cartItems: List<CartItem>
    ): Result<String> {
        var currentPath = "orders"
        return try {
            val uid = requireUserId()
            val trimmedName = customerName.trim()
            val trimmedPhone = phone.trim()
            val trimmedAddress = address.trim()
            val trimmedNotes = notes?.trim()?.takeIf { it.isNotEmpty() }

            require(trimmedName.length in 2..100) { "يرجى إدخال اسم صحيح (حرفين على الأقل)." }
            require(trimmedPhone.length in 6..30) { "يرجى إدخال رقم هاتف صحيح." }
            require(trimmedAddress.length in 5..400) { "يرجى إدخال عنوان توصيل واضح." }
            require(cartItems.isNotEmpty()) { "سلة المشتريات فارغة." }

            // Aggregate quantities per productId in case user added two sizes of same item
            val requestedPerProduct = cartItems
                .groupBy { it.product.id }
                .mapValues { entry -> entry.value.sumOf { it.quantity.toLong() } }

            val orderRef = db.collection("orders").document()
            currentPath = orderRef.path

            val orderItems = cartItems.map { item ->
                OrderItem(
                    productId = item.product.id,
                    productName = item.product.name,
                    size = item.selectedSize,
                    quantity = item.quantity.toLong(),
                    unitPrice = item.product.discountedPrice,
                    imageKey = item.product.imageKey
                ).toMap()
            }

            db.runTransaction { transaction ->
                val productRefs = requestedPerProduct.keys.associateWith { id ->
                    db.collection("products").document(id)
                }

                val productSnapshots = productRefs.mapValues { (_, ref) ->
                    transaction.get(ref)
                }

                var serverTotal = 0.0
                for ((productId, qtyNeeded) in requestedPerProduct) {
                    val snap = productSnapshots[productId]
                        ?: throw IllegalStateException("تعذر التحقق من توفر أحد المنتجات.")
                    if (!snap.exists()) {
                        throw IllegalStateException("أحد المنتجات لم يعد متوفراً في المتجر.")
                    }
                    val active = snap.getBoolean("active") ?: false
                    if (!active) {
                        throw IllegalStateException("المنتج «${snap.getString("name").orEmpty()}» غير متاح حالياً.")
                    }
                    val currentStock = snap.getLong("stockQuantity") ?: 0L
                    if (currentStock < qtyNeeded) {
                        val prodName = snap.getString("name") ?: "المنتج"
                        throw IllegalStateException("الكمية المتبقية من «$prodName» هي $currentStock فقط.")
                    }
                    val newStock = currentStock - qtyNeeded
                    val ref = productRefs.getValue(productId)
                    transaction.update(
                        ref,
                        mapOf(
                            "stockQuantity" to newStock,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }

                for (item in cartItems) {
                    val snap = productSnapshots.getValue(item.product.id)
                    val basePrice = snap.getDouble("price") ?: item.product.price
                    val discount = snap.getLong("discountPercent") ?: 0L
                    val effectivePrice = if (discount in 1..90) {
                        Math.round(basePrice * (100 - discount) / 100.0).toDouble()
                    } else {
                        basePrice
                    }
                    serverTotal += effectivePrice * item.quantity
                }

                val orderPayload = buildMap<String, Any> {
                    put("userId", uid)
                    put("customerName", trimmedName)
                    put("phone", trimmedPhone)
                    put("address", trimmedAddress)
                    if (trimmedNotes != null) put("notes", trimmedNotes.take(400))
                    put("items", orderItems)
                    put("totalAmount", serverTotal)
                    put("status", OrderStatus.PENDING.key)
                    put("createdAt", FieldValue.serverTimestamp())
                    put("updatedAt", FieldValue.serverTimestamp())
                }

                transaction.set(orderRef, orderPayload)
            }.await()

            Result.success(orderRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, currentPath)
            Result.failure(e)
        }
    }

    suspend fun cancelOrder(orderId: String): Result<Unit> {
        var docPath = "orders/$orderId"
        return try {
            val uid = requireUserId()
            require(orderId.isNotBlank()) { "معرّف الطلب غير صالح." }
            val ref = db.collection("orders").document(orderId)
            docPath = ref.path
            val snap = ref.get().await()
            if (!snap.exists()) return Result.failure(IllegalStateException("الطلب غير موجود."))
            if (snap.getString("userId") != uid) {
                return Result.failure(IllegalStateException("لا تملك صلاحية إلغاء هذا الطلب."))
            }
            if (snap.getString("status") != OrderStatus.PENDING.key) {
                return Result.failure(IllegalStateException("لا يمكن إلغاء الطلب بعد بدء التجهيز."))
            }
            ref.update(
                mapOf(
                    "status" to OrderStatus.CANCELLED.key,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }
}
