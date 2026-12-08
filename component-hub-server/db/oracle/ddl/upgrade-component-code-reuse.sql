WHENEVER SQLERROR EXIT FAILURE
SET DEFINE OFF

-- =====================================================================
-- Component Hub 增量升级：删除组件后编码可以重新使用
-- 背景：COMPONENT 的 UK_COMPONENT_CODE 是普通唯一约束，逻辑删除的行也会占用组件编码，
--       导致删掉组件后重新解析同名组件会撞唯一约束（组件英文名已经存在）。
-- 做法：改为只约束未删除行的函数索引（Oracle 不索引 NULL，删除行不参与唯一性）。
-- 幂等：可重复执行；已有数据在原约束下编码本就唯一，改建不会失败。
-- =====================================================================

DECLARE
    V_COUNT NUMBER;
BEGIN
    -- 1. 存在旧约束时先删除
    SELECT COUNT(*)
      INTO V_COUNT
      FROM USER_CONSTRAINTS
     WHERE TABLE_NAME = 'COMPONENT'
       AND CONSTRAINT_NAME = 'UK_COMPONENT_CODE'
       AND CONSTRAINT_TYPE = 'U';

    IF V_COUNT > 0 THEN
        EXECUTE IMMEDIATE 'ALTER TABLE COMPONENT DROP CONSTRAINT UK_COMPONENT_CODE';
    END IF;

    -- 2. 建立只覆盖未删除行的唯一索引（同名索引已存在时跳过）
    SELECT COUNT(*)
      INTO V_COUNT
      FROM USER_INDEXES
     WHERE TABLE_NAME = 'COMPONENT'
       AND INDEX_NAME = 'UK_COMPONENT_CODE';

    IF V_COUNT = 0 THEN
        EXECUTE IMMEDIATE 'CREATE UNIQUE INDEX UK_COMPONENT_CODE ON COMPONENT (CASE WHEN DELETED = 0 THEN CODE ELSE NULL END)';
    END IF;
END;
/

COMMIT;
