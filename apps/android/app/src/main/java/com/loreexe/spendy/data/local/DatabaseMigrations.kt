package com.loreexe.spendy.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/**
 * Migrazione Room 6 → 7 (release 0.8.4).
 *
 * - `local_transactions.time`: ora del movimento, default `12:00` per le righe
 *   già presenti (DC-116).
 * - `local_categories.icon`: icona del catalogo, default `tag`; per le
 *   categorie predefinite si semina la mappatura approvata (DC-117), così gli
 *   archivi esistenti mostrano subito le icone giuste.
 */
object DatabaseMigrations {
    val MIGRATION_6_7: Migration = object : Migration(6, 7) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE local_transactions ADD COLUMN time TEXT NOT NULL DEFAULT '12:00'",
            )
            db.execSQL(
                "ALTER TABLE local_categories ADD COLUMN icon TEXT NOT NULL DEFAULT 'tag'",
            )
            DEFAULT_CATEGORY_ICONS.forEach { (name, icon) ->
                db.execSQL(
                    "UPDATE local_categories SET icon = ? WHERE name = ?",
                    arrayOf(icon, name),
                )
            }
        }
    }

    /** Room 7 → 8: colore decorativo del conto (DC-128). */
    val MIGRATION_7_8: Migration = object : Migration(7, 8) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE local_accounts ADD COLUMN color TEXT NOT NULL DEFAULT ''",
            )
        }
    }

    /**
     * Room 8 → 9: riferimento al trasferimento di chiusura del salvadanaio
     * (BUG-044/AND-DATA-08). Le righe legacy restano con valore NULL e vengono
     * riconosciute al ripristino dalla descrizione del movimento.
     */
    val MIGRATION_8_9: Migration = object : Migration(8, 9) {
        override fun migrate(db: SupportSQLiteDatabase) {
            db.execSQL(
                "ALTER TABLE local_savings ADD COLUMN closingTransactionUuid TEXT",
            )
        }
    }

    /** Mappatura nome → icona delle categorie predefinite (DC-117). */
    private val DEFAULT_CATEGORY_ICONS = listOf(
        "Altro" to "tag",
        "Alimentari" to "shopping-cart",
        "Casa e bollette" to "house",
        "Trasporti" to "car",
        "Salute" to "heart-pulse",
        "Svago e tempo libero" to "gamepad-2",
        "Shopping" to "shopping-bag",
        "Lavoro e studio" to "briefcase",
        "Risparmio" to "piggy-bank",
    )
}
