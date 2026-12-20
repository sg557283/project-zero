package com.zero.assistant.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Entity(tableName = "zero_contacts", primaryKeys = ["id", "phoneNumber"])
data class ZeroContact(
    val id: Long,
    val displayName: String,
    val phoneNumber: String,
)

@Dao
interface ZeroContactDao {
    @Query("SELECT * FROM zero_contacts ORDER BY displayName COLLATE NOCASE")
    suspend fun all(): List<ZeroContact>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun replaceAll(contacts: List<ZeroContact>)

    @Query("DELETE FROM zero_contacts")
    suspend fun clear()
}

@Database(entities = [ZeroContact::class], version = 1, exportSchema = false)
abstract class ZeroContactDatabase : RoomDatabase() {
    abstract fun contacts(): ZeroContactDao
}

class ZeroContactRepository(context: Context) {
    private val appContext = context.applicationContext
    private val database = Room.databaseBuilder(appContext, ZeroContactDatabase::class.java, "zero_contacts")
        .fallbackToDestructiveMigration(false)
        .build()

    suspend fun contacts(): List<ZeroContact> = database.contacts().all()

    suspend fun sync(): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            if (ContextCompat.checkSelfPermission(appContext, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                error("Contacts permission is required.")
            }
            val rows = mutableListOf<ZeroContact>()
            appContext.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.CONTACT_ID,
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER,
                ),
                null,
                null,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} COLLATE NOCASE",
            )?.use { cursor ->
                val id = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.CONTACT_ID)
                val name = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)
                val number = cursor.getColumnIndexOrThrow(ContactsContract.CommonDataKinds.Phone.NUMBER)
                while (cursor.moveToNext()) {
                    val displayName = cursor.getString(name).orEmpty()
                    val phone = cursor.getString(number).orEmpty()
                    if (displayName.isNotBlank() && phone.isNotBlank()) {
                        rows += ZeroContact(cursor.getLong(id), displayName, phone)
                    }
                }
            }
            database.contacts().clear()
            database.contacts().replaceAll(rows)
            rows.size
        }
    }
}
