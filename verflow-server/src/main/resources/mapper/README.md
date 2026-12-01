# MyBatis XML Mapper

作者：laosuye

简单单表 CRUD 优先使用 MyBatis-Plus `BaseMapper` 与条件构造器，无需新增 XML。
多表关联、统计聚合、复杂分页和动态条件较多的 SQL 维护在本目录的 XML Mapper 文件中。
禁止使用 `@Select`、`@Insert`、`@Update`、`@Delete` 等注解内嵌 SQL。
