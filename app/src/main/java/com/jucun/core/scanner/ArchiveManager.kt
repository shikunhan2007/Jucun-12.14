package com.jucun.core.scanner

import androidx.documentfile.provider.DocumentFile
import com.jucun.core.model.FileInfo

data class ArchiveMoveResult(
    val fileName: String,
    val success: Boolean,
    val message: String,
    val originalUri: String,
    val targetUri: String? = null,
    val targetParentUri: String? = null
)

data class ArchiveMovePlanItem(
    val file: FileInfo,
    val targetFolder: DocumentFile,
    val targetCategory: String
)

data class ArchivePreviewItem(
    val source: String,
    val fileName: String,
    val originalCategory: String,
    val targetCategory: String,
    val originalParentUri: String?,
    val targetParentUri: String?,
    val needsMove: Boolean,
    val folders: List<String> = listOf(targetCategory)
)

class ArchiveManager(private val categories: List<String>) {
    fun createPreviewPlan(
        files: List<FileInfo>,
        categoryFolders: Map<String, DocumentFile>
    ): List<ArchivePreviewItem> {

        return files
            .filter { it.category in categories }
            .map { file ->

                val targetFolder = categoryFolders[file.category]
                val targetParentUri = targetFolder?.uri?.toString()

                ArchivePreviewItem(
                    source = file.uri,
                    fileName = file.name,
                    originalCategory = file.category,
                    targetCategory = file.category,
                    originalParentUri = file.parentUri,
                    targetParentUri = targetParentUri,
                    needsMove = targetParentUri == null ||
                            file.parentUri?.let(::identity) != identity(targetParentUri)
                )
            }
    }

    // 创建已选分类的文件夹
    // 注意：只有用户确认执行整理时才允许调用
    fun createCategoryFolders(
        root: DocumentFile, created: (DocumentFile)->Unit = {}
    ): Map<String, DocumentFile> {

        require(root.isDirectory) {
            "选择的位置不是文件夹"
        }

        val result = mutableMapOf<String, DocumentFile>()

        for (category in categories) {

            val existingFolder = root.findFile(category)

            val categoryFolder = if (
                existingFolder != null && existingFolder.isDirectory
            ) {
                existingFolder

            } else if (existingFolder == null) {

                root.createDirectory(category)?.also { made ->
                    check(made.name==category && made.isDirectory) { "系统创建的文件夹名称不匹配" }
                    created(made)
                }
                    ?: throw IllegalStateException(
                        "无法创建分类文件夹：$category"
                    )

            } else {

                throw IllegalStateException(
                    "名称冲突：$category 已存在，但它不是文件夹"
                )
            }

            check(categoryFolder.name == category && categoryFolder.canWrite()) { "目标目录名称不匹配或不可写" }
            result[category] = categoryFolder
        }

        return result
    }

    // 生成真正的移动计划
    fun createMovePlan(
        files: List<FileInfo>,
        categoryFolders: Map<String, DocumentFile>
    ): List<ArchiveMovePlanItem> {

        val plan = mutableListOf<ArchiveMovePlanItem>()

        for (file in files) {

            val targetCategory = file.category

            if (targetCategory !in categories) {
                continue
            }

            val targetFolder = categoryFolders[targetCategory]
                ?: continue

            // 已经在目标文件夹中的文件不移动
            if (file.parentUri?.let(::identity) == identity(targetFolder.uri.toString())) {
                continue
            }

            plan.add(
                ArchiveMovePlanItem(
                    file = file,
                    targetFolder = targetFolder,
                    targetCategory = targetCategory
                )
            )
        }

        return plan
    }

    internal fun executeMovePlan(docs: SafDocuments, plan: List<ArchiveMovePlanItem>): List<ArchiveMoveResult> {
        val batch = java.util.UUID.randomUUID().toString()
        return plan.map { item ->
            val f = item.file
            try {
                val t = docs.journal.send(f,batch,destination = item.targetFolder.uri.toString())
                ArchiveMoveResult(f.name,true,"归档已核验",f.uri,t.moved,t.to)
            } catch (e: Exception) {
                ArchiveMoveResult(f.name,false,friendly(e),f.uri)
            }
        }
    }
}
