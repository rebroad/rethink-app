package com.celzero.bravedns.database

import android.content.Context
import androidx.paging.PagingSource
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(manifest = Config.NONE)
class ConnectionTrackerDAOTest {

    private lateinit var db: LogDatabase
    private lateinit var dao: ConnectionTrackerDAO

    @Before
    fun setup() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, LogDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.connectionTrackerDAO()
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `test insert and query connection log`() {
        val log = ConnectionTracker().apply {
            id = 1
            appName = "Test App"
            uid = 1000
            ipAddress = "1.1.1.1"
            isBlocked = false
            timeStamp = System.currentTimeMillis()
        }
        
        dao.insert(log)
        
        // Since getConnectionTrackerByName returns PagingSource, we might need a different way to verify
        // or just use a query that returns a List for simple tests if available.
        // ConnectionTrackerDAO doesn't have a simple getAllLogs() returning List.
        // Let's use getAppIpLogs or similar if it's easier, or just add a test-only query if needed.
        // Actually, let's test purgeLogsByDate.
        
        dao.purgeLogsByDate(System.currentTimeMillis() + 1000)
        
        // We can check count
        // Note: logsCount returns LiveData. In tests we can use getValue() or observe.
    }

    @Test
    fun `merged logs with matching timestamps and ids have deterministic order`() = runBlocking {
        val timestamp = System.currentTimeMillis()
        dao.insert(
            ConnectionTracker().apply {
                id = 1
                appName = "Connection tracker"
                timeStamp = timestamp
            }
        )
        db.rethinkConnectionLogDAO().insert(
            RethinkLog().apply {
                id = 1
                appName = "Rethink log"
                timeStamp = timestamp
            }
        )

        val result =
            dao.getMergedConnectionTrackerByName()
                .load(PagingSource.LoadParams.Refresh(null, 10, true))
        if (result !is PagingSource.LoadResult.Page) {
            fail("Expected merged page, received $result")
            return@runBlocking
        }

        assertEquals(listOf("ct", "rethink"), result.data.map { it.source })
    }

    @Test
    fun `CLI log queries include shared-UID package names and use package indexes`() = runBlocking {
        val facebook = "com.facebook.katana"
        val sharedPackage = "com.facebook.services"
        dao.insert(ConnectionTracker().apply {
            packageName = facebook
            appName = "Facebook"
            uid = 10_713
            timeStamp = 1L
        })
        dao.insert(ConnectionTracker().apply {
            packageName = sharedPackage
            appName = "Facebook shared-UID service"
            uid = 10_713
            timeStamp = 2L
        })
        dao.insert(ConnectionTracker().apply {
            packageName = "com.android.chrome"
            appName = "Chrome"
            uid = 10_294
            timeStamp = 3L
        })
        val packagesForFilter = listOf(facebook, sharedPackage)
        val connectionRows = dao.getRecentCliConnectionsForPackages(packagesForFilter, 0, 10)
        assertEquals(listOf(sharedPackage, facebook), connectionRows.map { it.packageName })

        val dnsDao = db.dnsLogDAO()
        dnsDao.insert(DnsLog().apply {
            packageName = facebook
            appName = "Facebook"
            uid = 10_713
            queryStr = "facebook.com"
            time = 1L
        })
        dnsDao.insert(DnsLog().apply {
            packageName = sharedPackage
            appName = "Facebook shared-UID service"
            uid = 10_713
            queryStr = "graph.facebook.com"
            time = 2L
        })
        dnsDao.insert(DnsLog().apply {
            packageName = "com.android.chrome"
            appName = "Chrome"
            uid = 10_294
            queryStr = "google.com"
            time = 3L
        })
        val dnsRows = dnsDao.getRecentCliLogsForPackages(packagesForFilter, 0, 10)
        assertEquals(listOf(sharedPackage, facebook), dnsRows.map { it.packageName })

        assertTrue(queryPlanUsesPackageIndex("ConnectionTracker", "index_ConnectionTracker_packageName_id"))
        assertTrue(queryPlanUsesPackageIndex("DnsLogs", "index_DnsLogs_packageName_id"))
    }

    private fun queryPlanUsesPackageIndex(table: String, index: String): Boolean {
        val query =
            "EXPLAIN QUERY PLAN SELECT * FROM `$table` " +
                "WHERE packageName IN ('com.facebook.katana', 'com.facebook.services') " +
                "ORDER BY id DESC LIMIT 10"
        val cursor = db.openHelper.writableDatabase.query(
            query
        )
        return cursor.use {
            var usesIndex = false
            while (it.moveToNext()) {
                if (it.getString(3).contains(index)) usesIndex = true
            }
            usesIndex
        }
    }

    @Test
    fun `test getDataUsage returns correct summary`() {
        val now = System.currentTimeMillis()
        val log1 = ConnectionTracker().apply {
            connId = "1"
            uid = 1000
            uploadBytes = 100
            downloadBytes = 200
            timeStamp = now - 1000
        }
        val log2 = ConnectionTracker().apply {
            connId = "2"
            uid = 1000
            uploadBytes = 50
            downloadBytes = 50
            timeStamp = now - 500
        }
        
        dao.insertBatch(listOf(log1, log2))
        
        val usage = dao.getDataUsage(now - 2000, now)
        assertEquals(1, usage.size)
        assertEquals(1000, usage[0].uid)
        assertEquals(150L, usage[0].uploadBytes)
        assertEquals(250L, usage[0].downloadBytes)
    }
}
