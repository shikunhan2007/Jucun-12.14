
package com.jucun.core.classification

data class CategoryTestCase(
    val fileName: String,
    val expectedMainCategory: String,
    val expectedSubCategory: String,
    val reason: String
)

object CategoryKnowledgeTestSet {

    val cases = listOf(

        // 学业
        CategoryTestCase(
            "2026年大学英语四级成绩单.pdf",
            "学业", "成绩证明", "正式语言考试成绩证明"
        ),
        CategoryTestCase(
            "学校在读证明.pdf",
            "学业", "学籍证明", "证明学生在校状态"
        ),
        CategoryTestCase(
            "自动控制原理课程教学大纲.pdf",
            "学业", "课程资料", "课程教学安排和要求"
        ),
        CategoryTestCase(
            "高等数学期末复习笔记.docx",
            "学业", "学习记录", "自主整理的学习笔记"
        ),
        CategoryTestCase(
            "大学物理模拟试卷.pdf",
            "学业", "考试资料", "用于考试训练的试卷"
        ),
        CategoryTestCase(
            "电路分析课程实验报告.docx",
            "学业", "课程作业", "明确属于课程实验"
        ),
        CategoryTestCase(
            "本科毕业设计答辩PPT.pptx",
            "学业", "毕业材料", "明确属于毕业答辩"
        ),

        // 科研
        CategoryTestCase(
            "电力系统优化调度期刊论文.pdf",
            "科研", "学术文献", "正式学术论文"
        ),
        CategoryTestCase(
            "新能源消纳文献阅读笔记.docx",
            "科研", "文献学习", "围绕科研文献形成的笔记"
        ),
        CategoryTestCase(
            "综合能源系统科研计划书.docx",
            "科研", "科研计划", "科研课题研究方案"
        ),
        CategoryTestCase(
            "储热实验数据分析.xlsx",
            "科研", "实验资料", "科研实验数据分析"
        ),
        CategoryTestCase(
            "科研项目中期检查报告.pdf",
            "科研", "项目管理", "科研项目过程管理"
        ),
        CategoryTestCase(
            "一种储热装置专利申请书.docx",
            "科研", "成果材料", "科研知识产权申请"
        ),

        // 竞赛
        CategoryTestCase(
            "全国大学生数学建模竞赛通知.pdf",
            "竞赛", "竞赛通知", "竞赛组织方发布的通知"
        ),
        CategoryTestCase(
            "电子设计竞赛团队报名表.xlsx",
            "竞赛", "报名材料", "竞赛团队报名信息"
        ),
        CategoryTestCase(
            "智能文件管理系统竞赛申报书.docx",
            "竞赛", "项目材料", "竞赛项目申报"
        ),
        CategoryTestCase(
            "节能控制系统竞赛作品说明书.docx",
            "竞赛", "作品材料", "竞赛作品说明"
        ),
        CategoryTestCase(
            "智能车竞赛答辩PPT.pptx",
            "竞赛", "答辩材料", "竞赛现场答辩展示"
        ),
        CategoryTestCase(
            "全国大学生电子设计竞赛获奖证书.pdf",
            "竞赛", "竞赛结果", "竞赛获奖证明"
        ),

        // 工作
        CategoryTestCase(
            "自动化专业个人求职简历.pdf",
            "工作", "求职材料", "个人求职申请材料"
        ),
        CategoryTestCase(
            "某科技公司校园招聘公告.pdf",
            "工作", "招聘资料", "企业发布的招聘信息"
        ),
        CategoryTestCase(
            "自动化工程师岗位面试记录.docx",
            "工作", "面试材料", "求职面试过程记录"
        ),
        CategoryTestCase(
            "企业岗位实习鉴定表.pdf",
            "工作", "实习材料", "职业实习评价材料"
        ),
        CategoryTestCase(
            "某企业Offer录用通知.pdf",
            "工作", "就业材料", "正式录用通知"
        ),
        CategoryTestCase(
            "项目组2026年工作周报.docx",
            "工作", "工作记录", "日常工作进度记录"
        ),

        // 生活
        CategoryTestCase(
            "个人身份证正反面.pdf",
            "生活", "身份证件", "个人身份证明"
        ),
        CategoryTestCase(
            "2026年房租电子发票.pdf",
            "生活", "财务票据", "租房费用票据"
        ),
        CategoryTestCase(
            "上海至沈阳高铁车票.pdf",
            "生活", "交通出行", "个人交通行程凭证"
        ),
        CategoryTestCase(
            "个人房屋租赁合同.pdf",
            "生活", "住宿租房", "个人租房合同"
        ),
        CategoryTestCase(
            "年度个人体检报告.pdf",
            "生活", "医疗健康", "个人健康检查材料"
        ),
        CategoryTestCase(
            "网上购物订单及售后凭证.pdf",
            "生活", "消费购物", "个人购物交易记录"
        ),
        CategoryTestCase(
            "2026年个人旅行计划.docx",
            "生活", "个人记录", "个人旅行安排"
        )
    )
}
