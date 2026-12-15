package com.jucun.core.classification

data class CategoryNode(
    val name: String,
    val subCategories: List<SubCategoryNode>
)

data class SubCategoryNode(
    val name: String,
    val examples: List<String>
)

/**
 * 分类树与 CategoryKnowledgeBase 保持一致：5 个一级类别、37 个二级类别。
 */
object CategoryTree {
    const val SUB_CATEGORY_COUNT = 37

    val categories: List<CategoryNode> = listOf(
        CategoryNode("学业", listOf(
            SubCategoryNode("成绩证明", listOf("四六级成绩单", "普通话成绩单", "期末成绩单", "考试成绩证明", "成绩排名证明")),
            SubCategoryNode("学籍证明", listOf("学生证", "在读证明", "学籍证明", "毕业证", "学位证")),
            SubCategoryNode("课程资料", listOf("课程表", "教学大纲", "课程通知", "课程讲义", "教材", "课件")),
            SubCategoryNode("学习记录", listOf("课堂笔记", "复习笔记", "知识整理", "错题集", "读书笔记")),
            SubCategoryNode("考试资料", listOf("考试试卷", "模拟试卷", "考试答案", "复习资料", "题库")),
            SubCategoryNode("课程作业", listOf("课程作业", "课程论文", "课程设计", "课程实验报告", "课程项目报告")),
            SubCategoryNode("毕业材料", listOf("毕业论文", "毕业设计", "开题报告", "毕业答辩PPT", "毕业实习报告")),
            SubCategoryNode("评优表彰", listOf("优秀学生干部审批表", "优秀团干部审批表", "校级荣誉推荐表", "评优公示")),
            SubCategoryNode("校园活动", listOf("校园观影沙龙展示", "社团活动策划书", "校园活动通知", "学生志愿活动总结")),
            SubCategoryNode("学生项目招募", listOf("大创项目成员招募", "大学生创新项目招募通知", "学生项目组招募公告", "学生项目组队通知"))
        )),
        CategoryNode("科研", listOf(
            SubCategoryNode("学术文献", listOf("学术论文", "期刊论文", "会议论文", "学位论文", "文献综述")),
            SubCategoryNode("文献学习", listOf("文献阅读笔记", "论文摘录", "文献翻译", "文献管理清单")),
            SubCategoryNode("科研计划", listOf("科研计划书", "课题申报书", "研究方案", "开题报告")),
            SubCategoryNode("实验资料", listOf("实验记录", "实验报告", "实验数据", "实验分析", "实验图片")),
            SubCategoryNode("项目管理", listOf("科研项目申请书", "中期检查报告", "项目进度报告", "结题报告")),
            SubCategoryNode("成果材料", listOf("专利申请书", "软件著作权材料", "科研成果证明", "论文录用通知"))
        )),
        CategoryNode("竞赛", listOf(
            SubCategoryNode("竞赛通知", listOf("竞赛通知", "竞赛章程", "比赛指南", "报名通知")),
            SubCategoryNode("报名材料", listOf("竞赛报名表", "团队信息表", "参赛承诺书")),
            SubCategoryNode("项目材料", listOf("竞赛申报书", "项目计划书", "商业计划书", "参赛作品说明书")),
            SubCategoryNode("作品材料", listOf("竞赛论文", "设计作品", "程序代码说明", "作品展示材料")),
            SubCategoryNode("答辩材料", listOf("答辩PPT", "演讲稿", "答辩记录", "评审意见")),
            SubCategoryNode("竞赛结果", listOf("获奖证书", "竞赛成绩单", "获奖名单", "参赛证明"))
        )),
        CategoryNode("工作", listOf(
            SubCategoryNode("求职材料", listOf("个人简历", "求职信", "个人作品集", "求职登记表")),
            SubCategoryNode("招聘资料", listOf("招聘公告", "岗位说明书", "企业招聘通知", "招聘考试资料")),
            SubCategoryNode("面试材料", listOf("面试通知", "面试题", "面试记录", "面试评价")),
            SubCategoryNode("实习材料", listOf("实习协议", "实习证明", "实习报告", "实习鉴定表")),
            SubCategoryNode("就业材料", listOf("Offer录用通知", "劳动合同", "三方协议", "就业推荐表")),
            SubCategoryNode("工作记录", listOf("工作周报", "工作总结", "会议纪要", "项目报告")),
            SubCategoryNode("项目管理", listOf("公司项目计划书", "项目进度跟踪表", "任务分配表", "项目验收总结报告")),
            SubCategoryNode("办公行政", listOf("公司会议纪要", "考勤管理制度", "部门会议通知", "办公用品采购申请"))
        )),
        CategoryNode("生活", listOf(
            SubCategoryNode("身份证件", listOf("身份证", "护照", "驾驶证", "学生优惠证件")),
            SubCategoryNode("财务票据", listOf("电子发票", "收据", "付款凭证", "银行流水", "缴费凭证")),
            SubCategoryNode("交通出行", listOf("火车票", "飞机行程单", "登机牌", "汽车票", "出行订单")),
            SubCategoryNode("住宿租房", listOf("租房合同", "住宿订单", "入住凭证", "房租缴费记录")),
            SubCategoryNode("医疗健康", listOf("医疗缴费单", "检查报告", "体检报告", "处方单")),
            SubCategoryNode("消费购物", listOf("购物订单", "商品发票", "售后凭证", "快递单")),
            SubCategoryNode("个人记录", listOf("旅行计划", "日程安排", "个人备忘录", "生活记录"))
        ))
    )

    val mainCategories: List<String>
        get() = categories.map { it.name }

    val allSubCategories: List<Pair<String, String>>
        get() = categories.flatMap { category ->
            category.subCategories.map { subCategory -> category.name to subCategory.name }
        }

    fun getSubCategories(mainCategory: String): List<String> =
        categories.firstOrNull { it.name == mainCategory }
            ?.subCategories?.map { it.name } ?: emptyList()

    fun isValid(mainCategory: String, subCategory: String): Boolean =
        getSubCategories(mainCategory).contains(subCategory)

    fun getExamples(mainCategory: String, subCategory: String): List<String> =
        categories.firstOrNull { it.name == mainCategory }
            ?.subCategories?.firstOrNull { it.name == subCategory }
            ?.examples ?: emptyList()

    fun checkConsistency(): Boolean =
        categories.size == 5 && allSubCategories.size == SUB_CATEGORY_COUNT &&
            allSubCategories.distinct().size == SUB_CATEGORY_COUNT
}
