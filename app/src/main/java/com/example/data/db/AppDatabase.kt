package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        WorkspaceEntity::class,
        DocumentEntity::class,
        ChatSessionEntity::class,
        ChatMessageEntity::class,
        MemoryNoteEntity::class,
        DocumentChunkEntity::class,
        SkillEntity::class,
        PluginEntity::class,
        ToolConfigEntity::class,
        FileVersionEntity::class,
        ToolExecutionLogEntity::class,
        WorkflowRunEntity::class,
        WorkflowTaskEntity::class,
        SavedPipelineEntity::class,
        LocalDatasetEntity::class,
    ],
    version = 6,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun workspaceDao(): WorkspaceDao
    abstract fun documentDao(): DocumentDao
    abstract fun chatDao(): ChatDao
    abstract fun memoryDao(): MemoryDao
    abstract fun documentChunkDao(): DocumentChunkDao
    abstract fun skillDao(): SkillDao
    abstract fun pluginDao(): PluginDao
    abstract fun toolEcosystemDao(): ToolEcosystemDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE documents ADD COLUMN isTemplate INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE chat_messages ADD COLUMN cachedTokens INTEGER NOT NULL DEFAULT 0")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS memory_notes (
                        id TEXT NOT NULL PRIMARY KEY,
                        scope TEXT NOT NULL,
                        workspaceId TEXT NOT NULL,
                        topic TEXT NOT NULL,
                        content TEXT NOT NULL,
                        importance INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_memory_notes_scope ON memory_notes(scope)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_memory_notes_workspaceId ON memory_notes(workspaceId)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS document_chunks (
                        id TEXT NOT NULL PRIMARY KEY,
                        documentId TEXT NOT NULL,
                        workspaceId TEXT NOT NULL,
                        fileName TEXT NOT NULL,
                        chunkIndex INTEGER NOT NULL,
                        sectionLabel TEXT NOT NULL,
                        content TEXT NOT NULL,
                        fileSignature TEXT NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        FOREIGN KEY(documentId) REFERENCES documents(id) ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_document_chunks_documentId ON document_chunks(documentId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_document_chunks_workspaceId ON document_chunks(workspaceId)")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS skills (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        description TEXT NOT NULL,
                        promptInstructions TEXT NOT NULL,
                        triggerHint TEXT NOT NULL,
                        isEnabled INTEGER NOT NULL,
                        isBuiltIn INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_skills_isEnabled ON skills(isEnabled)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS plugins (
                        id TEXT NOT NULL PRIMARY KEY,
                        name TEXT NOT NULL,
                        description TEXT NOT NULL,
                        baseUrl TEXT NOT NULL,
                        method TEXT NOT NULL,
                        headersJson TEXT NOT NULL,
                        defaultParamsJson TEXT NOT NULL,
                        isEnabled INTEGER NOT NULL,
                        isBuiltIn INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_plugins_isEnabled ON plugins(isEnabled)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS tool_configs (
                        toolId TEXT NOT NULL PRIMARY KEY,
                        isEnabled INTEGER NOT NULL,
                        lastStatus TEXT NOT NULL,
                        lastError TEXT,
                        lastRunAt INTEGER NOT NULL,
                        runCount INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS file_versions (
                        id TEXT NOT NULL PRIMARY KEY,
                        workspaceId TEXT NOT NULL,
                        fileName TEXT NOT NULL,
                        versionNumber INTEGER NOT NULL,
                        backupRelPath TEXT NOT NULL,
                        sizeBytes INTEGER NOT NULL,
                        sha256 TEXT NOT NULL,
                        operation TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_file_versions_workspaceId ON file_versions(workspaceId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_file_versions_fileName ON file_versions(fileName)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS tool_execution_logs (
                        executionId TEXT NOT NULL PRIMARY KEY,
                        sessionId TEXT NOT NULL,
                        workspaceId TEXT NOT NULL,
                        toolId TEXT NOT NULL,
                        category TEXT NOT NULL,
                        status TEXT NOT NULL,
                        durationMs INTEGER NOT NULL,
                        inputSummary TEXT NOT NULL,
                        outputSummary TEXT NOT NULL,
                        errorMessage TEXT,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tool_execution_logs_sessionId ON tool_execution_logs(sessionId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tool_execution_logs_toolId ON tool_execution_logs(toolId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tool_execution_logs_createdAt ON tool_execution_logs(createdAt)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS workflow_runs (
                        runId TEXT NOT NULL PRIMARY KEY,
                        workspaceId TEXT NOT NULL,
                        sessionId TEXT NOT NULL,
                        goal TEXT NOT NULL,
                        status TEXT NOT NULL,
                        currentStepId TEXT,
                        errorSummary TEXT,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_workflow_runs_workspaceId ON workflow_runs(workspaceId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_workflow_runs_sessionId ON workflow_runs(sessionId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_workflow_runs_status ON workflow_runs(status)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS workflow_tasks (
                        id TEXT NOT NULL PRIMARY KEY,
                        runId TEXT NOT NULL,
                        taskId TEXT NOT NULL,
                        orderIndex INTEGER NOT NULL,
                        title TEXT NOT NULL,
                        toolId TEXT NOT NULL,
                        argsJson TEXT NOT NULL,
                        dependsOnJson TEXT NOT NULL,
                        status TEXT NOT NULL,
                        retryCount INTEGER NOT NULL,
                        maxRetries INTEGER NOT NULL,
                        outputText TEXT NOT NULL,
                        errorMessage TEXT,
                        updatedAt INTEGER NOT NULL,
                        FOREIGN KEY(runId) REFERENCES workflow_runs(runId) ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_workflow_tasks_runId ON workflow_tasks(runId)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS saved_pipelines (
                        id TEXT NOT NULL PRIMARY KEY,
                        workspaceId TEXT NOT NULL,
                        name TEXT NOT NULL,
                        description TEXT NOT NULL,
                        kind TEXT NOT NULL,
                        stepsJson TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_saved_pipelines_workspaceId ON saved_pipelines(workspaceId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_saved_pipelines_name ON saved_pipelines(name)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_datasets (
                        id TEXT NOT NULL PRIMARY KEY,
                        workspaceId TEXT NOT NULL,
                        tableName TEXT NOT NULL,
                        sourceFile TEXT NOT NULL,
                        columnsJson TEXT NOT NULL,
                        rowsJson TEXT NOT NULL,
                        rowCount INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_datasets_workspaceId ON local_datasets(workspaceId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_datasets_tableName ON local_datasets(tableName)")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS tool_configs (
                        toolId TEXT NOT NULL PRIMARY KEY,
                        isEnabled INTEGER NOT NULL,
                        lastStatus TEXT NOT NULL,
                        lastError TEXT,
                        lastRunAt INTEGER NOT NULL,
                        runCount INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS file_versions (
                        id TEXT NOT NULL PRIMARY KEY,
                        workspaceId TEXT NOT NULL,
                        fileName TEXT NOT NULL,
                        versionNumber INTEGER NOT NULL,
                        backupRelPath TEXT NOT NULL,
                        sizeBytes INTEGER NOT NULL,
                        sha256 TEXT NOT NULL,
                        operation TEXT NOT NULL,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_file_versions_workspaceId ON file_versions(workspaceId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_file_versions_fileName ON file_versions(fileName)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS tool_execution_logs (
                        executionId TEXT NOT NULL PRIMARY KEY,
                        sessionId TEXT NOT NULL,
                        workspaceId TEXT NOT NULL,
                        toolId TEXT NOT NULL,
                        category TEXT NOT NULL,
                        status TEXT NOT NULL,
                        durationMs INTEGER NOT NULL,
                        inputSummary TEXT NOT NULL,
                        outputSummary TEXT NOT NULL,
                        errorMessage TEXT,
                        createdAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tool_execution_logs_sessionId ON tool_execution_logs(sessionId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tool_execution_logs_toolId ON tool_execution_logs(toolId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_tool_execution_logs_createdAt ON tool_execution_logs(createdAt)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS workflow_runs (
                        runId TEXT NOT NULL PRIMARY KEY,
                        workspaceId TEXT NOT NULL,
                        sessionId TEXT NOT NULL,
                        goal TEXT NOT NULL,
                        status TEXT NOT NULL,
                        currentStepId TEXT,
                        errorSummary TEXT,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_workflow_runs_workspaceId ON workflow_runs(workspaceId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_workflow_runs_sessionId ON workflow_runs(sessionId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_workflow_runs_status ON workflow_runs(status)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS workflow_tasks (
                        id TEXT NOT NULL PRIMARY KEY,
                        runId TEXT NOT NULL,
                        taskId TEXT NOT NULL,
                        orderIndex INTEGER NOT NULL,
                        title TEXT NOT NULL,
                        toolId TEXT NOT NULL,
                        argsJson TEXT NOT NULL,
                        dependsOnJson TEXT NOT NULL,
                        status TEXT NOT NULL,
                        retryCount INTEGER NOT NULL,
                        maxRetries INTEGER NOT NULL,
                        outputText TEXT NOT NULL,
                        errorMessage TEXT,
                        updatedAt INTEGER NOT NULL,
                        FOREIGN KEY(runId) REFERENCES workflow_runs(runId) ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_workflow_tasks_runId ON workflow_tasks(runId)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS saved_pipelines (
                        id TEXT NOT NULL PRIMARY KEY,
                        workspaceId TEXT NOT NULL,
                        name TEXT NOT NULL,
                        description TEXT NOT NULL,
                        kind TEXT NOT NULL,
                        stepsJson TEXT NOT NULL,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_saved_pipelines_workspaceId ON saved_pipelines(workspaceId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_saved_pipelines_name ON saved_pipelines(name)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS local_datasets (
                        id TEXT NOT NULL PRIMARY KEY,
                        workspaceId TEXT NOT NULL,
                        tableName TEXT NOT NULL,
                        sourceFile TEXT NOT NULL,
                        columnsJson TEXT NOT NULL,
                        rowsJson TEXT NOT NULL,
                        rowCount INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_datasets_workspaceId ON local_datasets(workspaceId)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_local_datasets_tableName ON local_datasets(tableName)")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE workspaces ADD COLUMN folderPath TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE workspaces ADD COLUMN folderTreeUri TEXT NOT NULL DEFAULT ''")
            }
        }

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: run {
                    val appContext = context.applicationContext
                    runCatching {
                        Room.databaseBuilder(
                            appContext,
                            AppDatabase::class.java,
                            "nexoai.db",
                        )
                            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                            .fallbackToDestructiveMigration()
                            .build()
                    }.getOrElse {
                        appContext.deleteDatabase("nexoai.db")
                        Room.databaseBuilder(
                            appContext,
                            AppDatabase::class.java,
                            "nexoai.db",
                        )
                            .fallbackToDestructiveMigration()
                            .build()
                    }
                }.also { INSTANCE = it }
            }
        }
    }
}
