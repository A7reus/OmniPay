package com.jumergeconflict.omnipay.data.db

import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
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
}

@Dao
interface ContactDao {
    @Query("SELECT * FROM contacts ORDER BY nameEn") fun observe(): Flow<List<Contact>>
    @Query("SELECT * FROM contacts ORDER BY nameEn") suspend fun all(): List<Contact>
    @Query("DELETE FROM contacts") suspend fun clear()
    @Insert suspend fun insert(items: List<Contact>)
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
    @Query("SELECT * FROM agents") fun observe(): Flow<List<AgentConnection>>
    @Query("SELECT * FROM agents WHERE agent = :agent") suspend fun get(agent: AgentKind): AgentConnection?
    @Query("DELETE FROM agents") suspend fun clear()
    @Insert suspend fun insert(items: List<AgentConnection>)
}

/** A copy of what the server last said, so there is something to show at once and without internet. The server's version always wins. */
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
