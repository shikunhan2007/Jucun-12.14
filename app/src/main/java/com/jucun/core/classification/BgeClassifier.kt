
package com.jucun.core.classification

import android.content.Context
import kotlin.math.sqrt

class BgeClassifier(private val context: Context) : AutoCloseable {

    // 中文模型
    private val runner = lazy { BgeOnnxRunner(context) }

    // 英文模型按需加载，避免一开始就占用额外内存
    private val englishRunner = lazy {
        BgeEnglishOnnxRunner(context)
    }

    fun testEnglishModel(): Int {
        return englishRunner.value.testEmbedding()
    }

    // Only fixed label vectors are bundled. Document vectors never go to disk.
    private fun bundled(language: String, dimension: Int): Map<String, FloatArray>? = runCatching {
        java.io.DataInputStream(context.assets.open("categories-$language.bin").buffered()).use { data ->
            val expected = CategoryTree.allSubCategories.map { "${it.first}/${it.second}" }.toSet()
            require(data.readInt() == expected.size)
            val result = mutableMapOf<String,FloatArray>()
            repeat(expected.size) {
                val key = data.readUTF()
                require(key in expected && data.readInt() == dimension)
                result[key] = FloatArray(dimension) { data.readFloat().also { require(it.isFinite()) } }
            }
            require(result.keys == expected)
            result
        }
    }.getOrNull()

    // 中文类别向量
    private val subCategoryEmbeddings by lazy {
        bundled("zh",512) ?:
        CategoryKnowledgeBase.knowledge.associate { item ->

            val description = buildString {
                append("这是")
                append(item.mainCategory)
                append("类别中的")
                append(item.subCategory)
                append("资料。")

                append(item.definition)

                append("典型文件包括：")
                append(item.positiveExamples.joinToString("、"))
                append("。")

                append("核心关键词包括：")
                append(item.coreKeywords.joinToString("、"))
                append("。")

                append("辅助关键词包括：")
                append(item.auxiliaryKeywords.joinToString("、"))
                append("。")
            }

            "${item.mainCategory}/${item.subCategory}" to
                    runner.value.getEmbedding(description, addInstruction = false)
        }
    }

    // 英文类别描述，包含分类树中的全部二级类别。
    private val englishDescriptions = mapOf(

        // 学业
        "学业/成绩证明" to
                "Academic grade records, transcripts, GPA reports, examination results, student rankings and academic performance certificates.",

        "学业/学籍证明" to
                "Student enrollment records, enrollment verification, student status certificates, student registration documents, class lists and student identity records.",

        "学业/课程资料" to
                "University course materials, textbooks, lecture notes, course slides, course syllabi, textbook chapters, subject theories and learning materials for academic courses.",

        "学业/学习记录" to
                "Personal study notes, learning logs, reading notes, study plans, learning summaries and records of daily academic learning.",

        "学业/考试资料" to
                "Exam papers, past examination questions, examination review materials, practice tests, answer keys and exam preparation documents.",

        "学业/课程作业" to
                "Course assignments, homework, coursework, assignment instructions, problem sets, course exercises and submitted academic assignments.",

        "学业/毕业材料" to
                "Graduation documents, graduation applications, graduation theses, degree applications, diploma records and university graduation procedures.",

        "学业/评优表彰" to
                "School honor applications, student leadership award nominations, campus commendation approval forms, student merit evaluations and school honor announcements.",

        "学业/校园活动" to
                "Extracurricular campus events, student club event plans, film discussion salons, campus event agendas, presentations and activity summaries.",

        "学业/学生项目招募" to
                "Recruitment notices seeking student teammates for campus innovation, entrepreneurship or hands-on projects, including member requirements and instructions for joining.",

        // 科研
        "科研/学术文献" to
                "Published scientific and academic research documents, including peer-reviewed journal articles, conference papers, scholarly papers, technical research reports, institutional research reports, scientific white papers, literature reviews, energy technology research reports and published studies. These documents present research findings, scientific analysis, technical investigations, methodology, references and conclusions. They are written to communicate or document research knowledge, not to apply for a student competition or manage a competition project.",

        "科研/文献学习" to
                "Literature review notes, research paper reading notes, annotated bibliographies, literature summaries and academic reading records.",

        "科研/科研计划" to
                "Research proposals, research plans, research objectives, research project applications, grant proposals and research schedules.",

        "科研/实验资料" to
                "Raw and operational records produced during the execution of scientific experiments and laboratory tests. Examples include raw measurement data, sensor readings, laboratory notebooks, experimental logs, test setup parameters, equipment calibration records, step-by-step experimental procedures, specimen observations and unprocessed simulation outputs. These files document the actual process and raw evidence of conducting an experiment. They are not general research papers, published scientific articles, institutional technology reports, industry studies, literature reviews or analytical reports that discuss existing research.",

        "科研/项目管理" to
                "Research project administration and management documents, including research project schedules, milestones, task assignments, research progress tracking, team responsibilities, resource allocation, project meeting records, research budgets, project management plans and internal coordination documents. These documents focus on organizing and tracking an ongoing scientific research project rather than presenting research findings or experimental data.",

        "科研/成果材料" to
                "Research achievements, scientific publications, patents, research awards, technical achievements and project result documents.",

        // 竞赛
        "竞赛/竞赛通知" to
                "Competition announcements, contest notices, competition rules, contest schedules, calls for participation and competition guidelines.",

        "竞赛/报名材料" to
                "Competition registration forms, team registration documents, participant information, application forms and contest enrollment materials.",

        "竞赛/项目材料" to
                "Documents specifically prepared for an academic competition, innovation contest, student entrepreneurship competition or technical contest. They include contest project proposals, competition application plans, team project descriptions, contest-specific technical solutions, competition project objectives, innovation statements and materials explaining why a team is entering a competition. The defining feature is an explicit competition participation purpose, not merely discussing a technical project or presenting scientific research.",

        "竞赛/作品材料" to
                "Completed entries and final deliverables submitted by participants to an organized competition for evaluation and judging. Examples include a finished competition software application, submitted source code, a completed hardware prototype, a fabricated engineering device, a competition design portfolio and a final contest demonstration package. These files must represent an actual completed entry created for a specific competition. General scientific papers, published research reports, technical articles, industry studies, technology reviews, theoretical analyses and descriptions of existing commercial technologies are not competition submissions.",

        "竞赛/答辩材料" to
                "Competition defense presentations, contest presentation slides, defense speeches, demonstration scripts and project defense documents.",

        "竞赛/竞赛结果" to
                "Competition results, award certificates, contest rankings, winning announcements, competition scores and prize notifications.",

        // 工作
        "工作/求职材料" to
                "Job application documents, resumes, CVs, cover letters, personal portfolios and job application materials.",

        "工作/招聘资料" to
                "Recruitment announcements, job descriptions, job vacancies, hiring notices, employer information and recruitment requirements.",

        "工作/面试材料" to
                "Interview preparation documents, interview questions, interview notes, interview feedback and job interview records.",

        "工作/实习材料" to
                "Internship agreements, internship reports, internship applications, internship evaluations and workplace training records.",

        "工作/就业材料" to
                "Employment contracts, job offer letters, onboarding documents, employment certificates and formal employment records.",

        "工作/工作记录" to
                "Work logs, daily work reports, weekly reports, monthly work summaries, work progress records and professional activity records.",

        "工作/项目管理" to
                "Work project plans, project schedules, project requirements, task tracking, project progress reports and workplace project management documents.",

        "工作/办公行政" to
                "Office administration documents, meeting minutes, administrative notices, approval forms, internal policies, office procedures and business correspondence.",

        // 生活
        "生活/身份证件" to
                "Personal identification documents, identity cards, passports, driver's licenses, personal certificates and identity verification records.",

        "生活/财务票据" to
                "Financial receipts, invoices, payment records, bank statements, transaction records, bills and personal financial documents.",

        "生活/交通出行" to
                "Travel tickets, train tickets, flight tickets, transportation bookings, travel itineraries, route information and trip arrangements.",

        "生活/住宿租房" to
                "Rental agreements, lease contracts, accommodation bookings, rent payment records, housing documents and residential information.",

        "生活/医疗健康" to
                "Medical reports, health examination records, hospital documents, prescriptions, medical bills and personal healthcare records.",

        "生活/消费购物" to
                "Shopping orders, purchase receipts, product invoices, warranty documents, delivery records and consumer transaction information.",

        "生活/个人记录" to
                "Personal diaries, private notes, personal plans, daily life records, individual reflections and personal documents."
    )

    // 英文类别向量，第一次处理英文时才生成
    private val englishSubCategoryEmbeddings by lazy {
        bundled("en",384) ?:

        CategoryKnowledgeBase.knowledge.associate { item ->

            val key = "${item.mainCategory}/${item.subCategory}"

            val description = englishDescriptions[key]
                ?: throw IllegalStateException(
                    "Missing English category description: $key"
                )

            key to englishRunner.value.getEmbedding(
                description,
                addInstruction = false
            )
        }
    }

    private val prototypes = mutableMapOf<Pair<Boolean,String>,FloatArray>()
    fun customScores(text: String, rules: List<CustomRule>): Map<String,Float> {
        val english = isEnglishText(text)
        fun vector(value: String, query: Boolean) = if (english)
            englishRunner.value.getEmbedding(value,query) else runner.value.getEmbedding(value,query)
        val input = vector(text,true)
        return rules.associate { rule ->
            val prototype = prototypes.getOrPut(english to rule.description) { vector(rule.description,false) }
            rule.label to cosineSimilarity(input,prototype)
        }
    }

    // 判断文本主要使用英语还是中文
    private fun isEnglishText(text: String): Boolean {

        var englishLetters = 0
        var chineseCharacters = 0

        for (char in text) {

            if (
                char in 'a'..'z' ||
                char in 'A'..'Z'
            ) {
                englishLetters++
            }

            if (isChinese(char)) {
                chineseCharacters++
            }
        }

        return englishLetters > chineseCharacters
    }

    private fun isChinese(char: Char): Boolean {
        val code = char.code

        return code in 0x4E00..0x9FFF ||
                code in 0x3400..0x4DBF ||
                code in 0xF900..0xFAFF
    }

    // 根据语言选择对应模型，计算各二级类别的相似度。
    fun getSubCategoryScores(
        text: String,
        addInstruction: Boolean = true
    ): Map<String, Float> {

        if (text.isBlank()) return emptyMap()

        val useEnglish = isEnglishText(text)

        val textEmbedding: FloatArray
        val categoryEmbeddings: Map<String, FloatArray>

        if (useEnglish) {

            textEmbedding = englishRunner.value.getEmbedding(
                text,
                addInstruction
            )

            categoryEmbeddings = englishSubCategoryEmbeddings

        } else {

            textEmbedding = runner.value.getEmbedding(
                text,
                addInstruction
            )

            categoryEmbeddings = subCategoryEmbeddings
        }

        return categoryEmbeddings.mapValues { (_, categoryVector) ->
            cosineSimilarity(textEmbedding, categoryVector)
        }
    }

    // 将子类别分数汇总为主类别分数
    fun getScores(
        text: String,
        addInstruction: Boolean = true
    ): Map<String, Float> {

        val subScores = getSubCategoryScores(text, addInstruction)

        if (subScores.isEmpty()) return emptyMap()

        return CategoryTree.mainCategories.associateWith { main ->

            subScores
                .filterKeys { it.startsWith("$main/") }
                .values
                .maxOrNull() ?: 0f
        }
    }

    // 获取最匹配的主类别和子类别
    fun classifySubCategory(text: String): Pair<String, String>? {

        val best = getSubCategoryScores(text)
            .maxByOrNull { it.value }
            ?: return null

        val parts = best.key.split("/", limit = 2)

        if (parts.size != 2) return null

        return parts[0] to parts[1]
    }

    // 获取最匹配的主类别
    fun classify(fileName: String): String {

        return getScores(fileName, true)
            .maxByOrNull { it.value }
            ?.key ?: "未分类"
    }

    // 计算余弦相似度
    private fun cosineSimilarity(
        vectorA: FloatArray,
        vectorB: FloatArray
    ): Float {

        require(vectorA.size == vectorB.size) {
            "Embedding dimensions do not match"
        }

        var dotProduct = 0f
        var normA = 0f
        var normB = 0f

        for (i in vectorA.indices) {
            dotProduct += vectorA[i] * vectorB[i]
            normA += vectorA[i] * vectorA[i]
            normB += vectorB[i] * vectorB[i]
        }

        if (normA <= 0f || normB <= 0f) return 0f

        return dotProduct / (sqrt(normA) * sqrt(normB))
    }

    override fun close() {

        if (runner.isInitialized()) runner.value.close()

        if (englishRunner.isInitialized()) {
            englishRunner.value.close()
        }
    }
}
