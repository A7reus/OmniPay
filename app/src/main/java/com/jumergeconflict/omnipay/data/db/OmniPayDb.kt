package com.jumergeconflict.omnipay.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import com.jumergeconflict.omnipay.data.Account
import com.jumergeconflict.omnipay.data.AgentLink
import com.jumergeconflict.omnipay.data.AgentRequest
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.MoneyRequest
import com.jumergeconflict.omnipay.data.Notice
import com.jumergeconflict.omnipay.data.Txn
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM account WHERE id = 1") fun observe(): Flow<Account?>
    @Query("SELECT * FROM account WHERE id = 1") suspend fun get(): Account?
    @Upsert suspend fun upsert(account: Account)
}

@Dao
interface ContactDao {
    // People who can be paid come first.
    @Query("SELECT * FROM contacts ORDER BY coalesce(onOmniPay, 1) DESC, nameEn COLLATE NOCASE") fun observe(): Flow<List<Contact>>
    @Query("SELECT * FROM contacts ORDER BY coalesce(onOmniPay, 1) DESC, nameEn COLLATE NOCASE") suspend fun all(): List<Contact>
    @Query("DELETE FROM contacts WHERE fromPhone = :fromPhone") suspend fun clear(fromPhone: Boolean)
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(items: List<Contact>)
}

@Dao
interface TxnDao {
    @Query("SELECT * FROM transactions ORDER BY timestamp DESC") fun observe(): Flow<List<Txn>>
    @Query("SELECT * FROM transactions ORDER BY timestamp DESC") suspend fun all(): List<Txn>
    @Query("SELECT * FROM transactions WHERE id = :id") suspend fun get(id: String): Txn?
    @Query("DELETE FROM transactions") suspend fun clear()
    @Insert suspend fun insert(items: List<Txn>)
}

@Dao
interface NoticeDao {
    @Query("SELECT * FROM notifications ORDER BY timestamp DESC") fun observe(): Flow<List<Notice>>
    @Query("SELECT * FROM notifications ORDER BY timestamp DESC") suspend fun all(): List<Notice>
    @Query("DELETE FROM notifications") suspend fun clear()
    @Insert suspend fun insert(items: List<Notice>)
}

@Dao
interface AgentDao {
    @Query("SELECT * FROM agents ORDER BY createdAt DESC") fun observe(): Flow<List<AgentLink>>
    @Query("SELECT * FROM agents ORDER BY createdAt DESC") suspend fun all(): List<AgentLink>
    @Query("DELETE FROM agents") suspend fun clear()
    @Insert suspend fun insert(items: List<AgentLink>)

    @Query("SELECT * FROM agent_requests ORDER BY createdAt") fun observeRequests(): Flow<List<AgentRequest>>
    @Query("SELECT * FROM agent_requests ORDER BY createdAt") suspend fun requests(): List<AgentRequest>
    @Query("DELETE FROM agent_requests") suspend fun clearRequests()
    @Insert suspend fun insertRequests(items: List<AgentRequest>)
}

@Dao
interface MoneyRequestDao {
    @Query("SELECT * FROM money_requests ORDER BY createdAt DESC") fun observe(): Flow<List<MoneyRequest>>
    @Query("SELECT * FROM money_requests ORDER BY createdAt DESC") suspend fun all(): List<MoneyRequest>
    @Query("DELETE FROM money_requests") suspend fun clear()
    @Insert suspend fun insert(items: List<MoneyRequest>)
}

/** A copy of what the server last said, so there is something to show at once and without internet. The server's version always wins. */
@Database(
    entities = [Account::class, Contact::class, Txn::class, Notice::class, AgentLink::class, AgentRequest::class, MoneyRequest::class],
    version = 4, // only a copy of the server's data, but keep it across updates (MIGRATIONS): it says whose face opens the app
    exportSchema = false,
)
abstract class OmniPayDb : RoomDatabase() {
    abstract fun account(): AccountDao
    abstract fun contacts(): ContactDao
    abstract fun txns(): TxnDao
    abstract fun notices(): NoticeDao
    abstract fun agents(): AgentDao
    abstract fun moneyRequests(): MoneyRequestDao
}

/** Without these an update starts the copy empty, and the app has to ask the server whose it is before it can open (cachedAccount). */
val MIGRATIONS = arrayOf(
    object : androidx.room.migration.Migration(3, 4) {
        override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) = db.execSQL("ALTER TABLE contacts ADD COLUMN favourite INTEGER NOT NULL DEFAULT 0")
    },
)
