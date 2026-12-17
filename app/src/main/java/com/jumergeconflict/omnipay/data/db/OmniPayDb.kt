package com.jumergeconflict.omnipay.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.Upsert
import com.jumergeconflict.omnipay.data.Account
import com.jumergeconflict.omnipay.data.AgentConnection
import com.jumergeconflict.omnipay.data.AgentKind
import com.jumergeconflict.omnipay.data.Contact
import com.jumergeconflict.omnipay.data.Notice
import com.jumergeconflict.omnipay.data.Txn
import kotlinx.coroutines.flow.Flow

@Dao
interface AccountDao {
    @Query("SELECT * FROM account WHERE id = 1") fun observe(): Flow<Account?>
    @Query("SELECT * FROM account WHERE id = 1") suspend fun get(): Account?
    @Upsert suspend fun upsert(account: Account)

    /** Deducts only if the money is there. Returns the number of rows changed (0 = insufficient balance). */
    @Query("UPDATE account SET balance = balance - :amount WHERE id = 1 AND balance >= :amount")
    suspend fun deduct(amount: Long): Int
}

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts ORDER BY nameEn") fun observe(): Flow<List<Contact>>
    @Query("SELECT * FROM contacts ORDER BY nameEn") suspend fun all(): List<Contact>
    @Insert(onConflict = OnConflictStrategy.REPLACE) suspend fun insert(items: List<Contact>)
}

@Dao
interface TxnDao {
    @Query("SELECT * FROM transactions ORDER BY timestamp DESC") fun observe(): Flow<List<Txn>>
    @Query("SELECT * FROM transactions ORDER BY timestamp DESC") suspend fun all(): List<Txn>
    @Query("SELECT * FROM transactions WHERE id = :id") suspend fun get(id: String): Txn?
    @Insert suspend fun insert(items: List<Txn>)
}

@Dao
interface NoticeDao {
    @Query("SELECT * FROM notifications ORDER BY timestamp DESC") fun observe(): Flow<List<Notice>>
    @Query("SELECT * FROM notifications ORDER BY timestamp DESC") suspend fun all(): List<Notice>
    @Insert suspend fun insert(items: List<Notice>)
    @Query("UPDATE notifications SET read = 1") suspend fun markAllRead()
    @Query("UPDATE notifications SET read = 1 WHERE id IN (:ids)") suspend fun markRead(ids: List<Long>)
}

@Dao
interface AgentDao {
    @Query("SELECT * FROM agents") fun observe(): Flow<List<AgentConnection>>
    @Query("SELECT * FROM agents WHERE agent = :agent") suspend fun get(agent: AgentKind): AgentConnection?
    @Upsert suspend fun upsert(item: AgentConnection)
}

@Database(
    entities = [Account::class, Contact::class, Txn::class, Notice::class, AgentConnection::class],
    version = 1,
    exportSchema = false,
)
abstract class OmniPayDb : RoomDatabase() {
    abstract fun account(): AccountDao
    abstract fun contacts(): ContactDao
    abstract fun txns(): TxnDao
    abstract fun notices(): NoticeDao
    abstract fun agents(): AgentDao
}
