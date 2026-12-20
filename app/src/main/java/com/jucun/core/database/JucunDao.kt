
package com.jucun.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

@Dao
interface JucunDao {
    @Query("SELECT * FROM scan_session WHERE scanId=:id")
    suspend fun session(id: String): ScanSession?

    @Query("""SELECT s.*, COUNT(f.uri) AS total,
        COALESCE(SUM(CASE WHEN f.classificationStatus != 'PENDING' THEN 1 ELSE 0 END),0) AS processed,
        COALESCE(SUM(CASE WHEN f.classificationStatus = 'CLASSIFIED' THEN 1 ELSE 0 END),0) AS classified
        FROM scan_session s LEFT JOIN scanned_file f ON s.scanId=f.scanId AND f.uri NOT LIKE 'bin:%'
        WHERE s.scanId = (SELECT scanId FROM scan_session ORDER BY startedAt DESC LIMIT 1)
        GROUP BY s.scanId""")
    suspend fun latestSummary(): ScanSummary?

    @Query("""SELECT s.*, COUNT(f.uri) AS total,
        COALESCE(SUM(CASE WHEN f.classificationStatus != 'PENDING' THEN 1 ELSE 0 END),0) AS processed,
        COALESCE(SUM(CASE WHEN f.classificationStatus = 'CLASSIFIED' THEN 1 ELSE 0 END),0) AS classified
        FROM scan_session s LEFT JOIN scanned_file f ON s.scanId=f.scanId AND f.uri NOT LIKE 'bin:%'
        GROUP BY s.scanId ORDER BY s.startedAt DESC""")
    suspend fun history(): List<ScanSummary>

    @Query("""SELECT * FROM scanned_file WHERE rowid IN (
        SELECT MAX(f.rowid) FROM scanned_file f JOIN (
            SELECT uri, MAX(createdAt) AS lastTime FROM scanned_file
            WHERE uri NOT LIKE 'bin:%' AND classificationStatus NOT IN ('PENDING','FAILED') GROUP BY uri
        ) latest ON latest.uri=f.uri AND latest.lastTime=f.createdAt
        WHERE f.classificationStatus NOT IN ('PENDING','FAILED') GROUP BY f.uri)""")
    suspend fun latestIndex(): List<ScannedFile>

    @androidx.room.Transaction
    suspend fun resetQueue(session: ScanSession, rows: List<ScannedFile>) {
        deleteFilesByScanId(session.scanId)
        saveScan(session,rows)
    }


    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScanSession(session: ScanSession)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertScannedFiles(files: List<ScannedFile>)

    @Insert
    suspend fun insertFeedback(feedback: ClassificationFeedback)

    @Query("SELECT * FROM scanned_file WHERE scanId = :scanId AND uri NOT LIKE 'bin:%'")
    suspend fun getFilesByScanId(scanId: String): List<ScannedFile>

    @Query("SELECT * FROM scan_session ORDER BY startedAt DESC")
    suspend fun getAllScanSessions(): List<ScanSession>

    @Query("SELECT * FROM classification_feedback WHERE scanId = :scanId")
    suspend fun getFeedbackByScanId(scanId: String): List<ClassificationFeedback>

    // 查询某个文件的全部历史分类反馈
    @Query("""
        SELECT * FROM classification_feedback
        WHERE fileUri = :fileUri
        ORDER BY createdAt DESC
    """)
    suspend fun getFeedbackByFileUri(
        fileUri: String
    ): List<ClassificationFeedback>

    // 查询某个文件最近一次用户主动纠正的分类
    @Query("""
        SELECT * FROM classification_feedback
        WHERE fileUri = :fileUri
          AND feedbackType = 'USER_CORRECTION'
        ORDER BY createdAt DESC
        LIMIT 1
    """)
    suspend fun getLatestUserCorrection(
        fileUri: String
    ): ClassificationFeedback?

    @Query("DELETE FROM scanned_file WHERE scanId = :scanId AND uri NOT LIKE 'bin:%'")
    suspend fun deleteFilesByScanId(scanId: String)

    // 保存或更新用户设置
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveUserProfile(profile: UserProfile)

    // 读取用户设置
    @Query("SELECT * FROM user_profile WHERE id = 1")
    suspend fun getUserProfile(): UserProfile?

    // 保存清理操作记录
    @Insert
    suspend fun insertCleanupRecord(record: CleanupRecord)

    // 删除数据库中已经从手机删除的文件记录
    @Query("""
        DELETE FROM scanned_file
        WHERE scanId = :scanId AND uri = :uri
    """)
    suspend fun deleteScannedFile(
        scanId: String,
        uri: String
    )

    // 获取全部清理历史记录
    @Query("SELECT * FROM cleanup_record ORDER BY operationTime DESC")
    suspend fun getAllCleanupRecords(): List<CleanupRecord>

    // 删除一条指定的操作记录
    @Query("DELETE FROM cleanup_record WHERE id = :recordId")
    suspend fun deleteCleanupRecord(recordId: Long)

    // 清空全部操作日志
    @Query("DELETE FROM cleanup_record")
    suspend fun deleteAllCleanupRecords()

    // Reuse only matching bytes and names. An explicit correction wins across modes.
    @Query("""
        SELECT * FROM scanned_file WHERE rowid IN (
            SELECT f.rowid FROM scanned_file f JOIN scan_session s ON f.scanId = s.scanId
            WHERE f.uri IN (:uris) AND f.sha256 IS NOT NULL
              AND (f.userConfirmed = 1 OR (s.classifierVersion = :version
                  AND f.classificationStatus = 'CLASSIFIED'))

        ) ORDER BY userConfirmed DESC, createdAt DESC, rowid DESC
    """)
    suspend fun reusable(uris: List<String>, version: String): List<ScannedFile>

    // 查询所有已扫描的文件
    @Query("SELECT COUNT(DISTINCT uri) FROM scanned_file WHERE uri NOT LIKE 'bin:%'")
    suspend fun recordedLocations(): Int

    @Query("SELECT * FROM scanned_file ORDER BY lastModified DESC")
    suspend fun getAllFiles(): List<ScannedFile>

    // 更新单个文件的主类别、子类别，并标记为用户已确认
    @Query("""
        UPDATE scanned_file
        SET category = :category,
            subCategory = :subCategory,
            classificationStatus = CASE WHEN :category = '未分类' THEN 'NEEDS_REVIEW' ELSE 'CLASSIFIED' END,
            matchedKeyword = '人工指定', classificationReason = '用户选择', confidence = 0,
            createdAt = :changedAt, userConfirmed = 1
        WHERE scanId = :scanId
          AND uri = :uri
    """)
    suspend fun updateFileCategory(
        scanId: String,
        uri: String,
        category: String,
        subCategory: String,
        changedAt: Long = System.currentTimeMillis()
    )

    // 更新归档后文件的位置
    @Query("""
        UPDATE scanned_file
        SET uri = :newUri,
            parentUri = :newParentUri
        WHERE scanId = :scanId AND uri = :oldUri
    """)
    suspend fun updateFileUri(
        scanId: String,
        oldUri: String,
        newUri: String,
        newParentUri: String?
    )

    // URI prefixes are encoded. Use exact component boundaries, never SQL LIKE wildcards.
    @Query("""UPDATE OR REPLACE scanned_file
        SET uri=:newPrefix || substr(uri,length(:oldPrefix)+1),
            parentUri=CASE WHEN parentUri=:oldDir OR substr(parentUri,1,length(:oldDir)+1)=:oldDir || '/'
                THEN :newDir || substr(parentUri,length(:oldDir)+1) ELSE parentUri END
        WHERE substr(uri,1,length(:oldPrefix)+1)=:oldPrefix || '/' """)
    suspend fun shiftFolder(oldPrefix:String,newPrefix:String,oldDir:String,newDir:String)

    @Query("DELETE FROM scanned_file WHERE uri = :uri")
    suspend fun forgetLocation(uri: String)

    @Query("UPDATE OR REPLACE scanned_file SET uri=:dest, parentUri=:parent WHERE uri=:source")
    suspend fun relocate(source: String, dest: String, parent: String)

    @androidx.room.Transaction
    suspend fun saveScan(session: ScanSession, rows: List<ScannedFile>) {
        insertScanSession(session)
        if (rows.isNotEmpty()) insertScannedFiles(rows)
    }

    @Query("UPDATE OR REPLACE scanned_file SET uri=:dest, parentUri=:parent, name=:name WHERE uri=:source")
    suspend fun relocateNamed(source: String,dest: String,parent: String,name: String)

    @Query("SELECT * FROM scanned_file WHERE uri=:uri AND classificationStatus NOT IN ('PENDING','FAILED') ORDER BY createdAt DESC,rowid DESC LIMIT 1")
    suspend fun latestAt(uri: String): ScannedFile?

    @Query("UPDATE archive_record SET operationType='RESOLVED', result='已转入后续批次，请查看最新结果' WHERE batchId=:batch AND originalUri=:uri AND operationType IN ('MOVE_FAILED','STOPPED')")
    suspend fun resolveRetry(batch: String,uri: String)

    @Query("SELECT count(*) FROM archive_record WHERE batchId=:batch AND originalUri=:uri AND operationType IN ('MOVE_FAILED','STOPPED')")
    suspend fun retryable(batch: String,uri: String): Int

    @Query("SELECT count(*) FROM archive_record WHERE batchId=:batch AND originalUri=:uri AND operationType=:kind")
    suspend fun logged(batch: String,uri: String,kind: String): Int

    @Query("SELECT count(*) FROM cleanup_record WHERE fileUri=:uri AND operationTime=:time AND operationType=:kind")
    suspend fun cleanupLogged(uri: String,time: Long,kind: String): Int

    // 保存归档操作记录
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertArchiveRecord(record: ArchiveRecord)

    // 查询全部归档操作记录
    @Query("SELECT * FROM archive_record ORDER BY operationTime DESC")
    suspend fun getAllArchiveRecords(): List<ArchiveRecord>

    // 查询某个文件的归档记录
    @Query("""
        SELECT * FROM archive_record
        WHERE originalUri = :fileUri OR targetUri = :fileUri
        ORDER BY operationTime DESC
    """)
    suspend fun getArchiveRecordsByFileUri(
        fileUri: String
    ): List<ArchiveRecord>
}

data class ScanSummary(@androidx.room.Embedded val session: ScanSession, val total: Int,
                       val processed: Int, val classified: Int)
