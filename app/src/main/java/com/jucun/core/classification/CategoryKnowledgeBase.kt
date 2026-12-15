
package com.jucun.core.classification

data class CategoryKnowledge(
    val mainCategory: String,
    val subCategory: String,
    val definition: String,
    val positiveExamples: List<String>,
    val negativeExamples: List<String>,
    val keywords: List<String>,
    val confusingCategories: List<String>,

    // 核心关键词：优先用于分类判断
    val coreKeywords: List<String> = keywords.take(3),

    // 辅助关键词：需要结合上下文判断
    val auxiliaryKeywords: List<String> = keywords.drop(3),

    // 排除关键词：用于识别容易混淆的类别
    val excludeKeywords: List<String> = emptyList()
)

object CategoryKnowledgeBase {

    val knowledge: List<CategoryKnowledge> = listOf(

        // 学业
        CategoryKnowledge(
            "学业", "成绩证明",
            "用于证明学生考试成绩、语言考试成绩或学习排名的正式材料。",
            listOf("四六级成绩单", "普通话成绩单", "期末成绩单", "考试成绩证明", "成绩排名证明"),
            listOf("考试试卷", "课程作业", "模拟试卷"),
            listOf("成绩单", "考试成绩", "成绩证明", "成绩排名", "四六级", "普通话成绩"),
            listOf("学业/考试资料", "学业/学籍证明")
        ),
        CategoryKnowledge(
            "学业", "学籍证明",
            "用于证明学生身份、在校状态、学籍信息或学历学位情况的正式材料。",
            listOf("学生证", "在读证明", "学籍证明", "毕业证", "学位证"),
            listOf("成绩单", "课程表", "求职简历"),
            listOf("学生证", "在读证明", "学籍证明", "毕业证", "学位证"),
            listOf("学业/成绩证明", "生活/身份证件")
        ),
        CategoryKnowledge(
            "学业", "课程资料",
            "用于大学或其他学校课程学习和教学活动的基础资料，包括课程教材、教材章节、教学大纲、课程讲义、教师课件、课堂教学内容、学科基础理论和专业知识。既包括中文课程资料，也包括英文教材、英文课程章节、英文专业课件和外文教学资料。例如 Newton's Laws（牛顿定律）、Electric Potential（电势）、Fundamentals of Physics（物理学基础）等教材章节和知识内容。",
            listOf(
                "课程表", "教学大纲", "课程通知", "课程讲义", "教材", "课件",
                "大学物理教材", "高等数学教材", "电路原理教材",
                "Chapter 2 Newton's Laws",
                "Chapter 7 Electric Potential",
                "Fundamentals of Physics",
                "Engineering Mathematics",
                "Principles of Electrical Engineering",
                "Lecture Notes",
                "Course Materials",
                "Textbook Chapter",
                "Physics Lecture",
                "Mechanics Textbook",
                "Introduction to Calculus"
            ),
            listOf(
                "课堂笔记", "课程作业", "考试试卷",
                "文献阅读笔记", "学术论文",
                "科研实验报告", "竞赛项目报告",
                "个人工作项目报告"
            ),
            listOf(
                "课程表",
                "教学大纲",
                "课程通知",
                "课程讲义",
                "教材",
                "课件",
                "textbook",
                "lecture notes",
                "course materials",
                "course syllabus",
                "course chapter",
                "chapter",
                "physics",
                "mathematics",
                "mechanics",
                "Newton's laws",
                "electric potential",
                "electrical engineering",
                "calculus",
                "thermodynamics",
                "electromagnetism",
                "fundamentals of physics",
                "principles of engineering"
            ),
            listOf(
                "学业/学习记录",
                "学业/课程作业",
                "科研/学术文献",
                "科研/文献学习"
            ),
            coreKeywords = listOf(
                "textbook",
                "lecture notes",
                "course materials",
                "course syllabus",
                "课程讲义",
                "教材",
                "教学大纲"
            ),
            auxiliaryKeywords = listOf(
                "course chapter",
                "chapter",
                "physics",
                "mathematics",
                "mechanics",
                "Newton's laws",
                "electric potential",
                "electrical engineering",
                "calculus",
                "thermodynamics",
                "electromagnetism",
                "fundamentals of physics",
                "principles of engineering",
                "课程表",
                "课程通知",
                "课件"
            ),
            excludeKeywords = listOf(
                "research paper",
                "journal article",
                "conference paper",
                "科研实验报告",
                "竞赛项目申报书",
                "工作周报"
            )
        ),
        CategoryKnowledge(
            "学业", "学习记录",
            "学生在学习过程中自主整理、记录和积累的知识内容。",
            listOf("课堂笔记", "复习笔记", "知识整理", "错题集", "读书笔记"),
            listOf("教师课件", "考试试卷", "课程论文"),
            listOf("课堂笔记", "复习笔记", "知识整理", "错题集", "读书笔记"),
            listOf("学业/课程资料", "学业/考试资料")
        ),
        CategoryKnowledge(
            "学业", "考试资料",
            "用于考试准备、模拟训练或正式考试的试题、答案和复习材料。",
            listOf("考试试卷", "模拟试卷", "考试答案", "复习资料", "题库"),
            listOf("考试成绩单", "课堂笔记", "课程讲义"),
            listOf("考试试卷", "模拟试卷", "考试答案", "题库", "复习资料"),
            listOf("学业/成绩证明", "学业/学习记录")
        ),
        CategoryKnowledge(
            "学业", "课程作业",
            "为完成学校课程教学要求而提交的作业、课程论文、课程设计或实验报告。",
            listOf("课程作业", "课程论文", "课程设计", "课程实验报告", "课程项目报告"),
            listOf("科研实验报告", "竞赛申报书", "毕业论文"),
            listOf("课程作业", "课程论文", "课程设计", "课程实验报告", "课程项目报告"),
            listOf("科研/实验资料", "竞赛/项目材料", "学业/毕业材料")
        ),
        CategoryKnowledge(
            "学业", "毕业材料",
            "围绕毕业要求形成的论文、设计、开题、答辩和毕业实习材料。",
            listOf("毕业论文", "毕业设计", "开题报告", "毕业答辩PPT", "毕业实习报告"),
            listOf("普通课程论文", "科研项目结题报告", "竞赛答辩PPT"),
            listOf("毕业论文", "毕业设计", "毕业答辩", "毕业实习报告"),
            listOf("科研/科研计划", "竞赛/答辩材料", "学业/课程作业")
        ),
        CategoryKnowledge(
            "学业", "评优表彰",
            "用于申报、推荐、评审或公布校内荣誉和表彰。适用于学生综合表现评优、团学评先和校级荣誉评定。",
            listOf("优秀学生干部审批表", "优秀团干部审批表", "校级荣誉推荐表", "评优公示"),
            listOf("在读证明", "考试成绩单", "比赛获奖证书"),
            listOf("优秀团干部", "评优审批", "评优推荐", "校级荣誉", "表彰名单", "评先评优"),
            listOf("学业/学籍证明", "学业/成绩证明", "竞赛/竞赛结果")
        ),
        CategoryKnowledge(
            "学业", "校园活动",
            "记录学校、院系、社团组织的非正式课程活动，包括活动通知、流程、策划、现场展示和总结。文档的用途是开展或记录校园活动。",
            listOf("校园观影沙龙展示", "社团活动策划书", "校园活动通知", "学生志愿活动总结"),
            listOf("课程教学大纲", "课堂作业", "竞赛章程", "体检报告"),
            listOf("校园活动", "观影沙龙", "社团活动", "校园讲座", "活动策划", "活动流程"),
            listOf("学业/课程资料", "学业/课程作业", "竞赛/竞赛通知")
        ),
        CategoryKnowledge(
            "学业", "学生项目招募",
            "面向学生为创新创业、实践或其他校内项目寻找团队成员，主要内容是招募岗位、报名对象、成员要求或加入方式。",
            listOf("大创项目成员招募", "大学生创新项目招募通知", "学生项目组招募公告", "学生项目组队通知"),
            listOf("科研实验报告", "企业招聘公告", "竞赛规则公告", "项目立项申报书"),
            listOf("项目成员招募", "大创招募", "团队招募", "招募核心成员", "队员招募", "项目组队"),
            listOf("科研/实验资料", "科研/科研计划", "工作/招聘资料", "竞赛/报名材料")
        ),

        // 科研
        CategoryKnowledge(
            "科研", "学术文献",
            "用于科研阅读、引用和学术研究的正式出版或学位文献。",
            listOf("学术论文", "期刊论文", "会议论文", "学位论文", "文献综述"),
            listOf("文献阅读笔记", "课程论文", "竞赛论文"),
            listOf("期刊论文", "会议论文", "学术论文", "文献综述", "DOI"),
            listOf("科研/文献学习", "学业/课程作业", "竞赛/作品材料")
        ),
        CategoryKnowledge(
            "科研", "文献学习",
            "围绕学术文献形成的阅读、摘录、翻译和文献管理记录。",
            listOf("文献阅读笔记", "论文摘录", "文献翻译", "文献管理清单"),
            listOf("正式发表论文", "课程复习笔记", "竞赛项目计划书"),
            listOf("文献阅读", "论文摘录", "文献翻译", "文献管理"),
            listOf("科研/学术文献", "学业/学习记录")
        ),
        CategoryKnowledge(
            "科研", "科研计划",
            "为科研课题或研究任务制定的目标、方法、路线和实施方案。",
            listOf("科研计划书", "课题申报书", "研究方案", "开题报告"),
            listOf("课程作业计划", "竞赛申报书", "毕业答辩PPT"),
            listOf("科研计划", "课题申报", "研究方案", "技术路线"),
            listOf("学业/毕业材料", "竞赛/项目材料")
        ),
        CategoryKnowledge(
            "科研", "实验资料",
            "科研实验过程中形成的实验记录、数据、分析报告和实验图像。",
            listOf("实验记录", "实验报告", "实验数据", "实验分析", "实验图片"),
            listOf("课程实验报告", "商品检测报告", "竞赛作品展示"),
            listOf("实验记录", "实验数据", "实验分析", "实验结果"),
            listOf("学业/课程作业", "竞赛/作品材料")
        ),
        CategoryKnowledge(
            "科研", "项目管理",
            "用于科研项目申报、执行跟踪、中期检查和结题验收的管理材料。",
            listOf("科研项目申请书", "中期检查报告", "项目进度报告", "结题报告"),
            listOf("竞赛项目计划书", "工作周报", "课程项目报告"),
            listOf("科研项目", "中期检查", "项目进度", "结题报告"),
            listOf("竞赛/项目材料", "工作/工作记录"),
            excludeKeywords = listOf(
                "竞赛项目申报书",
                "数学建模竞赛",
                "课程项目报告",
                "企业项目进度",
                "公司项目验收"
            )
        ),
        CategoryKnowledge(
            "科研", "成果材料",
            "用于证明科研成果、知识产权或论文发表录用情况的材料。",
            listOf("专利申请书", "软件著作权材料", "科研成果证明", "论文录用通知"),
            listOf("求职作品集", "竞赛获奖证书", "普通学术论文"),
            listOf("专利申请", "软件著作权", "科研成果", "论文录用"),
            listOf("竞赛/竞赛结果", "工作/求职材料")
        ),

        // 竞赛
        CategoryKnowledge(
            "竞赛", "竞赛通知",
            "由竞赛组织方发布的比赛通知、章程、报名要求和参赛指南。",
            listOf("竞赛通知", "竞赛章程", "比赛指南", "报名通知"),
            listOf("招聘通知", "课程通知", "会议通知"),
            listOf("竞赛通知", "竞赛章程", "比赛指南", "参赛指南"),
            listOf("工作/招聘资料", "学业/课程资料")
        ),
        CategoryKnowledge(
            "竞赛", "报名材料",
            "为参加竞赛而填写或签署的报名信息、团队信息和参赛承诺材料。",
            listOf("竞赛报名表", "团队信息表", "参赛承诺书"),
            listOf("求职登记表", "学生信息表", "课程选课表"),
            listOf("竞赛报名", "团队信息", "参赛承诺"),
            listOf("工作/求职材料", "学业/学籍证明")
        ),
        CategoryKnowledge(
            "竞赛", "项目材料",
            "用于描述竞赛项目目标、方案、商业模式和参赛项目内容的材料。",
            listOf("竞赛申报书", "项目计划书", "商业计划书", "参赛作品说明书"),
            listOf("科研课题申报书", "企业项目报告", "课程项目报告"),
            listOf("竞赛申报", "项目计划", "商业计划", "参赛作品说明"),
            listOf("科研/科研计划", "科研/项目管理", "学业/课程作业"),
            excludeKeywords = listOf(
                "科研课题申报书",
                "科研研究方案",
                "企业项目实施",
                "课程设计报告",
                "课程项目报告"
            )
        ),
        CategoryKnowledge(
            "竞赛", "作品材料",
            "用于展示竞赛作品本身、设计成果、程序实现和作品说明的材料。",
            listOf("竞赛论文", "设计作品", "程序代码说明", "作品展示材料"),
            listOf("学术论文", "毕业设计", "求职作品集"),
            listOf("竞赛论文", "设计作品", "程序代码", "作品展示"),
            listOf("科研/学术文献", "学业/毕业材料", "工作/求职材料")
        ),
        CategoryKnowledge(
            "竞赛", "答辩材料",
            "用于竞赛现场答辩、演讲展示和评审交流的材料。",
            listOf("答辩PPT", "演讲稿", "答辩记录", "评审意见"),
            listOf("毕业答辩PPT", "工作会议纪要", "课程汇报PPT"),
            listOf("竞赛答辩", "演讲稿", "评审意见", "答辩记录"),
            listOf("学业/毕业材料", "工作/工作记录")
        ),
        CategoryKnowledge(
            "竞赛", "竞赛结果",
            "用于证明竞赛参赛情况、竞赛成绩和获奖结果的正式材料。",
            listOf("获奖证书", "竞赛成绩单", "获奖名单", "参赛证明"),
            listOf("四六级成绩单", "科研成果证明", "学生证"),
            listOf("竞赛获奖", "获奖名单", "竞赛成绩", "参赛证明"),
            listOf("科研/成果材料", "学业/成绩证明", "生活/身份证件")
        ),

        // 工作
        CategoryKnowledge(
            "工作", "求职材料",
            "用于个人求职展示和求职申请的个人经历、能力与作品材料。",
            listOf("个人简历", "求职信", "个人作品集", "求职登记表"),
            listOf("竞赛报名表", "实习鉴定表", "学生信息表"),
            listOf("个人简历", "求职信", "个人作品集", "求职申请"),
            listOf("竞赛/报名材料", "工作/实习材料")
        ),
        CategoryKnowledge(
            "工作", "招聘资料",
            "由用人单位发布的招聘信息、岗位要求和招聘考试材料。",
            listOf("招聘公告", "岗位说明书", "企业招聘通知", "招聘考试资料"),
            listOf("竞赛通知", "课程通知", "面试通知"),
            listOf("招聘公告", "岗位说明", "招聘通知", "招聘考试"),
            listOf("竞赛/竞赛通知", "工作/面试材料")
        ),
        CategoryKnowledge(
            "工作", "面试材料",
            "围绕求职面试形成的通知、题目、过程记录和评价材料。",
            listOf("面试通知", "面试题", "面试记录", "面试评价"),
            listOf("竞赛答辩记录", "会议纪要", "考试试卷"),
            listOf("面试通知", "面试题", "面试记录", "面试评价"),
            listOf("竞赛/答辩材料", "工作/招聘资料")
        ),
        CategoryKnowledge(
            "工作", "实习材料",
            "用于记录、证明和评价职业实习过程的协议、报告和鉴定材料。",
            listOf("实习协议", "实习证明", "实习报告", "实习鉴定表"),
            listOf("毕业实习报告", "竞赛参赛证明", "劳动合同"),
            listOf("实习协议", "实习证明", "实习报告", "实习鉴定"),
            listOf("学业/毕业材料", "工作/就业材料")
        ),
        CategoryKnowledge(
            "工作", "就业材料",
            "用于确认录用、就业关系或毕业生就业手续的正式文件。",
            listOf("Offer录用通知", "劳动合同", "三方协议", "就业推荐表"),
            listOf("实习协议", "竞赛报名表", "招聘公告"),
            listOf("Offer", "录用通知", "劳动合同", "三方协议", "就业推荐表"),
            listOf("工作/实习材料", "工作/招聘资料")
        ),
        CategoryKnowledge(
            "工作", "工作记录",
            "在日常工作或职业项目执行过程中形成的进度、总结和会议记录。",
            listOf("工作周报", "工作总结", "会议纪要", "项目报告"),
            listOf("科研项目进度报告", "课程项目报告", "竞赛项目计划书"),
            listOf("工作周报", "工作总结", "会议纪要", "工作项目"),
            listOf("科研/项目管理", "竞赛/项目材料"),
            excludeKeywords = listOf(
                "科研项目进度报告",
                "科研项目结题报告",
                "竞赛项目计划书",
                "课程项目报告"
            )
        ),
        CategoryKnowledge(
            "工作", "项目管理",
            "用于企业或组织内部项目的计划制定、任务分配、进度跟踪、资源协调和项目验收。",
            listOf(
                "公司新产品研发项目计划书",
                "2026项目进度跟踪表",
                "软件开发任务分配表",
                "项目验收总结报告"
            ),
            listOf(
                "科研课题研究计划书",
                "数学建模竞赛项目申报书",
                "课程设计项目报告"
            ),
            listOf(
                "项目计划",
                "项目进度",
                "任务分配",
                "项目实施",
                "项目验收",
                "项目交付",
                "里程碑",
                "项目负责人",
                "项目总结"
            ),
            listOf(
                "科研/项目管理",
                "竞赛/项目材料",
                "学业/课程作业",
                "工作/工作记录"
            ),
            excludeKeywords = listOf(
                "科研课题研究计划书",
                "科研项目中期检查",
                "数学建模竞赛",
                "竞赛项目申报书",
                "课程设计项目报告"
            )
        ),
        CategoryKnowledge(
            "工作", "办公行政",
            "用于企业或组织日常行政管理、内部沟通、会议组织、制度管理和办公事务处理。",
            listOf(
                "公司年度会议纪要",
                "员工考勤管理制度",
                "部门会议通知",
                "办公用品采购申请"
            ),
            listOf(
                "项目实施进度报告",
                "个人求职简历",
                "科研项目中期检查报告"
            ),
            listOf(
                "会议纪要",
                "会议通知",
                "行政通知",
                "公司制度",
                "管理办法",
                "规章制度",
                "办公申请",
                "用印申请",
                "考勤管理",
                "部门公告",
                "内部通报",
                "行政表格"
            ),
            listOf(
                "工作/工作记录",
                "工作/项目管理",
                "生活/财务票据"
            ),
            excludeKeywords = listOf(
                "科研项目中期检查报告",
                "项目实施进度报告",
                "软件开发任务分配表",
                "项目验收总结报告"
            )
        ),

        // 生活
        CategoryKnowledge(
            "生活", "身份证件",
            "用于个人身份识别、资格证明或出行身份核验的证件材料。",
            listOf("身份证", "护照", "驾驶证", "学生优惠证件"),
            listOf("学生证", "学籍证明", "求职简历"),
            listOf("身份证", "护照", "驾驶证", "证件"),
            listOf("学业/学籍证明", "学业/成绩证明")
        ),
        CategoryKnowledge(
            "生活", "财务票据",
            "用于记录个人收付款、消费缴费或资金往来的票据和凭证。",
            listOf("电子发票", "收据", "付款凭证", "银行流水", "缴费凭证"),
            listOf("竞赛报名表", "成绩单", "购物商品介绍"),
            listOf("电子发票", "收据", "付款凭证", "银行流水", "缴费凭证"),
            listOf("生活/消费购物", "工作/就业材料")
        ),
        CategoryKnowledge(
            "生活", "交通出行",
            "用于证明或管理个人交通行程、车票和出行订单的材料。",
            listOf("火车票", "飞机行程单", "登机牌", "汽车票", "出行订单"),
            listOf("竞赛报名通知", "住宿订单", "购物订单"),
            listOf("火车票", "飞机行程单", "登机牌", "汽车票", "出行订单"),
            listOf("生活/住宿租房", "生活/消费购物")
        ),
        CategoryKnowledge(
            "生活", "住宿租房",
            "用于记录个人租房、住宿预订、入住和房租支付的材料。",
            listOf("租房合同", "住宿订单", "入住凭证", "房租缴费记录"),
            listOf("劳动合同", "实习协议", "火车票"),
            listOf("租房合同", "住宿订单", "入住凭证", "房租缴费"),
            listOf("工作/就业材料", "生活/财务票据", "生活/交通出行")
        ),
        CategoryKnowledge(
            "生活", "医疗健康",
            "用于记录个人医疗服务、检查、体检和诊疗过程的文件。",
            listOf("医疗缴费单", "检查报告", "体检报告", "处方单"),
            listOf("科研实验报告", "商品检测报告", "课程实验报告"),
            listOf("医疗缴费", "检查报告", "体检报告", "处方单"),
            listOf("生活/财务票据", "科研/实验资料")
        ),
        CategoryKnowledge(
            "生活", "消费购物",
            "用于记录个人商品购买、交易、售后和物流过程的材料。",
            listOf("购物订单", "商品发票", "售后凭证", "快递单"),
            listOf("电子发票", "交通出行订单", "工作项目订单"),
            listOf("购物订单", "商品发票", "售后凭证", "快递单"),
            listOf("生活/财务票据", "生活/交通出行")
        ),
        CategoryKnowledge(
            "生活", "个人记录",
            "用于管理个人日常安排、旅行计划、备忘和生活记录的材料。",
            listOf("旅行计划", "日程安排", "个人备忘录", "生活记录"),
            listOf("竞赛项目计划书", "科研计划书", "工作周报"),
            listOf("旅行计划", "日程安排", "个人备忘录", "生活记录"),
            listOf("竞赛/项目材料", "科研/科研计划", "工作/工作记录")
        )
    )

    fun get(mainCategory: String, subCategory: String): CategoryKnowledge? {
        return knowledge.firstOrNull {
            it.mainCategory == mainCategory &&
                    it.subCategory == subCategory
        }
    }

    fun getCategoryCount(): Int {
        return knowledge.size
    }

    fun getMainCategoryCount(): Int {
        return knowledge.map { it.mainCategory }.distinct().size
    }

    fun checkKnowledgeBase(): Boolean {
        val labels = knowledge.map { it.mainCategory to it.subCategory }
        return CategoryTree.checkConsistency() &&
                labels.size == CategoryTree.SUB_CATEGORY_COUNT &&
                labels.toSet() == CategoryTree.allSubCategories.toSet()
    }

    fun getCategoryCounts(): Map<String, Int> {
        return knowledge.groupingBy { it.mainCategory }.eachCount()
    }

    fun getAllDescriptions(): List<String> {
        return knowledge.map {
            "${it.mainCategory}类别中的${it.subCategory}资料。" +
                    "${it.definition}" +
                    "核心关键词：${it.coreKeywords.joinToString("、")}。" +
                    "辅助关键词：${it.auxiliaryKeywords.joinToString("、")}。" +
                    "典型文件：${it.positiveExamples.joinToString("、")}。"
        }
    }
}
