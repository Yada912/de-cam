package io.github.yada912.decam.engine.product

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import io.github.yada912.decam.core.product.CachedProduct
import io.github.yada912.decam.core.product.Product
import io.github.yada912.decam.core.product.ProductCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Plain SQLite, like card-scanner's vault. One table does not justify Room and its code generator. */
class SqliteProductCache(context: Context, name: String? = "products.db") :
    SQLiteOpenHelper(context, name, null, 1), ProductCache {

    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE product (
                code TEXT PRIMARY KEY NOT NULL, found INTEGER NOT NULL, name TEXT, brand TEXT,
                category TEXT, image_url TEXT, source TEXT, saved_at INTEGER NOT NULL)""",
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    override suspend fun get(code: String): CachedProduct? = withContext(Dispatchers.IO) {
        readableDatabase.rawQuery(
            "SELECT found, name, brand, category, image_url, source, saved_at FROM product WHERE code = ?", arrayOf(code),
        ).use { row ->
            if (!row.moveToFirst()) return@use null
            val product = if (row.getInt(0) == 1) {
                Product(code, row.getString(1), row.getString(2), row.getString(3), row.getString(4), row.getString(5) ?: "")
            } else {
                null
            }
            CachedProduct(code, product, row.getLong(6))
        }
    }

    override suspend fun put(entry: CachedProduct) {
        withContext(Dispatchers.IO) {
            val values = ContentValues().apply {
                put("code", entry.code)
                put("found", if (entry.product != null) 1 else 0)
                put("name", entry.product?.name)
                put("brand", entry.product?.brand)
                put("category", entry.product?.category)
                put("image_url", entry.product?.imageUrl)
                put("source", entry.product?.source)
                put("saved_at", entry.savedAtMs)
            }
            writableDatabase.insertWithOnConflict("product", null, values, SQLiteDatabase.CONFLICT_REPLACE)
        }
    }
}
