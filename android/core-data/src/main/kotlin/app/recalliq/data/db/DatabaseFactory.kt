package app.recalliq.data.db

import android.content.Context
import androidx.room.Room
import app.recalliq.data.security.DatabaseKeyProvider
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

/** Opens the SQLCipher-encrypted database. */
object DatabaseFactory {
    fun create(context: Context, keys: DatabaseKeyProvider): RecallDatabase {
        System.loadLibrary("sqlcipher")
        return Room.databaseBuilder(context, RecallDatabase::class.java, "recalliq.db")
            .openHelperFactory(SupportOpenHelperFactory(keys.passphrase()))
            .addMigrations(RecallDatabase.AddScannedFiles)
            .addCallback(RecallDatabase.FtsCallback)
            .build()
    }
}
