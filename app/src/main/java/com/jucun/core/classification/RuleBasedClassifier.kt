
package com.jucun.core.classification

import com.jucun.core.database.UserProfile

data class RuleClassificationResult(
    val mainCategory: String,
    val subCategory: String,
    val matchedKeyword: String,
    val confidence: Float
)

object RuleBasedClassifier {

    private data class Rule(
        val mainCategory: String,
        val subCategory: String,
        val keywords: List<String>
    )

    private val rules = listOf(

        // 学业
        Rule("学业", "成绩证明", listOf(
            "四六级成绩", "英语成绩单", "普通话成绩",
            "期末成绩单", "成绩排名", "考试成绩证明"
        )),
        Rule("学业", "学籍证明", listOf(
            "学生证", "在读证明", "学籍证明",
            "毕业证", "学位证"
        )),
        Rule("学业", "课程资料", listOf(
            "课程表", "教学大纲", "课程通知",
            "课程讲义", "教材", "课件"
        )),
        Rule("学业", "学习记录", listOf(
            "课堂笔记", "复习笔记", "知识整理",
            "错题集", "读书笔记"
        )),
        Rule("学业", "考试资料", listOf(
            "模拟试卷", "考试试卷", "考试答案",
            "复习资料", "题库"
        )),
        Rule("学业", "课程作业", listOf(
            "课程实验报告", "课程项目报告",
            "课程作业", "课程论文", "课程设计"
        )),
        Rule("学业", "毕业材料", listOf(
            "毕业实习报告", "毕业答辩", "毕业论文",
            "毕业设计"
        )),

        // 科研
        Rule("科研", "学术文献", listOf(
            "期刊论文", "会议论文", "学术论文",
            "学位论文", "文献综述"
        )),
        Rule("科研", "文献学习", listOf(
            "文献阅读笔记", "论文摘录",
            "文献翻译", "文献管理清单"
        )),
        Rule("科研", "科研计划", listOf(
            "科研计划书", "科研课题申报书",
            "课题申报书", "研究方案", "科研开题报告"
        )),
        Rule("科研", "实验资料", listOf(
            "科研实验记录", "科研实验报告",
            "实验数据", "实验分析", "实验图片"
        )),
        Rule("科研", "项目管理", listOf(
            "科研项目申请书",
            "科研项目中期检查报告",
            "科研项目中期检查",
            "科研项目进度报告",
            "科研项目结题报告",
            "科研项目验收报告"
        )),
        Rule("科研", "成果材料", listOf(
            "专利申请书", "软件著作权",
            "科研成果证明", "论文录用通知"
        )),

        // 竞赛
        Rule("竞赛", "竞赛通知", listOf(
            "竞赛通知", "竞赛章程", "比赛指南",
            "参赛指南", "报名通知"
        )),
        Rule("竞赛", "报名材料", listOf(
            "竞赛报名表", "团队信息表",
            "参赛承诺书"
        )),
        Rule("竞赛", "项目材料", listOf(
            "竞赛项目申报书", "竞赛申报书",
            "数学建模竞赛项目书",
            "参赛作品说明书", "竞赛商业计划书"
        )),
        Rule("竞赛", "作品材料", listOf(
            "竞赛论文", "竞赛设计作品",
            "竞赛程序代码说明", "竞赛作品展示材料"
        )),
        Rule("竞赛", "答辩材料", listOf(
            "竞赛答辩PPT", "竞赛演讲稿",
            "竞赛答辩记录", "竞赛评审意见"
        )),
        Rule("竞赛", "竞赛结果", listOf(
            "竞赛获奖证书", "竞赛成绩单",
            "竞赛获奖名单", "竞赛参赛证明"
        )),

        // 工作
        Rule("工作", "求职材料", listOf(
            "个人简历", "求职信", "个人作品集",
            "求职登记表", "求职申请"
        )),
        Rule("工作", "招聘资料", listOf(
            "招聘公告", "岗位说明书",
            "企业招聘通知", "招聘考试资料"
        )),
        Rule("工作", "面试材料", listOf(
            "面试通知", "面试题", "面试记录",
            "面试评价"
        )),
        Rule("工作", "实习材料", listOf(
            "实习协议", "实习证明",
            "实习报告", "实习鉴定表"
        )),
        Rule("工作", "就业材料", listOf(
            "Offer", "录用通知", "劳动合同",
            "三方协议", "就业推荐表"
        )),
        Rule("工作", "工作记录", listOf(
            "工作周报", "工作总结",
            "工作日报", "工作日志",
            "工作项目报告"
        )),
        Rule("工作", "项目管理", listOf(
            "公司新产品研发项目计划书",
            "企业项目进度跟踪表",
            "软件开发任务分配表",
            "企业项目验收总结报告",
            "公司项目实施方案",
            "项目里程碑计划",
            "项目交付报告"
        )),
        Rule("工作", "办公行政", listOf(
            "公司年度会议纪要",
            "部门会议纪要",
            "行政会议纪要",
            "部门会议通知",
            "行政通知",
            "公司制度",
            "员工考勤管理制度",
            "规章制度",
            "办公用品采购申请",
            "用印申请",
            "部门公告",
            "内部通报",
            "行政表格"
        )),

        // 生活
        Rule("生活", "身份证件", listOf(
            "身份证", "护照", "驾驶证",
            "学生优惠证件"
        )),
        Rule("生活", "财务票据", listOf(
            "电子发票", "收据", "付款凭证",
            "银行流水", "缴费凭证"
        )),
        Rule("生活", "交通出行", listOf(
            "火车票", "飞机行程单", "登机牌",
            "汽车票", "出行订单"
        )),
        Rule("生活", "住宿租房", listOf(
            "租房合同", "住宿订单",
            "入住凭证", "房租缴费记录"
        )),
        Rule("生活", "医疗健康", listOf(
            "医疗缴费单", "体检报告",
            "医疗检查报告", "处方单"
        )),
        Rule("生活", "消费购物", listOf(
            "购物订单", "商品发票",
            "售后凭证", "快递单"
        )),
        Rule("生活", "个人记录", listOf(
            "旅行计划", "日程安排",
            "个人备忘录", "生活记录"
        ))
    )

    /**
     * 根据文件名识别主类别和子类别。
     * 更长、更具体的关键词优先匹配。
     */
    fun classifyDetailed(
        fileName: String,
        profile: UserProfile? = null
    ): RuleClassificationResult {

        val normalizedName = fileName.lowercase()

        val matched = rules
            .flatMap { rule ->
                rule.keywords.map { keyword ->
                    Triple(rule, keyword, keyword.length)
                }
            }
            .filter { (_, keyword, _) ->
                normalizedName.contains(keyword.lowercase())
            }
            .maxByOrNull { it.third }

        if (matched != null) {
            return RuleClassificationResult(
                mainCategory = matched.first.mainCategory,
                subCategory = matched.first.subCategory,
                matchedKeyword = matched.second,
                confidence = 0.95f
            )
        }

        return RuleClassificationResult(
            mainCategory = "未分类",
            subCategory = "未分类",
            matchedKeyword = "",
            confidence = 0f
        )
    }

    /**
     * 保留旧接口，兼容原有调用代码。
     */
    fun classify(
        fileName: String,
        profile: UserProfile? = null
    ): String {
        return classifyDetailed(fileName, profile).mainCategory
    }
}
