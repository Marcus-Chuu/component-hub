WHENEVER SQLERROR EXIT FAILURE
SET DEFINE OFF

-- =====================================================================
-- Component Hub 增量升级：自动草稿定时扫描的前端开关
-- 适用：已经部署过旧版本的库（全新安装直接执行 schema.sql，无需本脚本）
-- 幂等：可重复执行，已存在的表/列会被跳过
-- 执行：sqlplus COMPONENT_HUB/密码@//host:port/service @upgrade-auto-draft-setting.sql
-- 注意：请确保客户端 NLS_LANG 与库字符集一致（如 .AL32UTF8），否则注释中文会乱码
-- =====================================================================

-- ---------- 1. 扫描日志增加「被判定为非组件文件而跳过」的数量 ----------
DECLARE
    V_COUNT NUMBER;
BEGIN
    SELECT COUNT(*)
      INTO V_COUNT
      FROM USER_TAB_COLUMNS
     WHERE TABLE_NAME = 'AUTO_DRAFT_LOG'
       AND COLUMN_NAME = 'SKIPPED_COUNT';

    IF V_COUNT = 0 THEN
        EXECUTE IMMEDIATE 'ALTER TABLE AUTO_DRAFT_LOG ADD (SKIPPED_COUNT NUMBER(10) DEFAULT 0 NOT NULL)';
        EXECUTE IMMEDIATE 'COMMENT ON COLUMN AUTO_DRAFT_LOG.SKIPPED_COUNT IS ''被判定为非组件文件而跳过的数量''';
    END IF;
END;
/

-- ---------- 2. 自动草稿定时扫描开关（单行配置，主键固定为 1，无需序列） ----------
DECLARE
    V_COUNT NUMBER;
BEGIN
    SELECT COUNT(*)
      INTO V_COUNT
      FROM USER_TABLES
     WHERE TABLE_NAME = 'AUTO_DRAFT_SETTING';

    IF V_COUNT = 0 THEN
        EXECUTE IMMEDIATE 'CREATE TABLE AUTO_DRAFT_SETTING (
            ID NUMBER(19) PRIMARY KEY,
            ENABLED NUMBER(1) DEFAULT 0 NOT NULL,
            CREATED_BY NUMBER(19) DEFAULT 0 NOT NULL,
            CREATED_AT TIMESTAMP(6) DEFAULT SYSTIMESTAMP NOT NULL,
            UPDATED_BY NUMBER(19) DEFAULT 0 NOT NULL,
            UPDATED_AT TIMESTAMP(6) DEFAULT SYSTIMESTAMP NOT NULL,
            CONSTRAINT CK_AUTO_DRAFT_SETTING_ID CHECK (ID = 1),
            CONSTRAINT CK_AUTO_DRAFT_SETTING_ENABLED CHECK (ENABLED IN (0, 1))
        )';
        EXECUTE IMMEDIATE 'COMMENT ON TABLE AUTO_DRAFT_SETTING IS ''自动草稿定时扫描开关（单行配置）''';
        EXECUTE IMMEDIATE 'COMMENT ON COLUMN AUTO_DRAFT_SETTING.ID IS ''主键，固定为 1''';
        EXECUTE IMMEDIATE 'COMMENT ON COLUMN AUTO_DRAFT_SETTING.ENABLED IS ''是否启用定时扫描（1 启用，0 停用）''';
        EXECUTE IMMEDIATE 'COMMENT ON COLUMN AUTO_DRAFT_SETTING.CREATED_BY IS ''创建人''';
        EXECUTE IMMEDIATE 'COMMENT ON COLUMN AUTO_DRAFT_SETTING.CREATED_AT IS ''创建时间''';
        EXECUTE IMMEDIATE 'COMMENT ON COLUMN AUTO_DRAFT_SETTING.UPDATED_BY IS ''更新人''';
        EXECUTE IMMEDIATE 'COMMENT ON COLUMN AUTO_DRAFT_SETTING.UPDATED_AT IS ''更新时间''';
    END IF;
END;
/

-- ---------- 3. 单行配置的初始值：默认停用，与配置项 component-hub.ai.auto-draft.enabled 的缺省值一致 ----------
INSERT INTO AUTO_DRAFT_SETTING (ID, ENABLED, CREATED_BY, UPDATED_BY)
SELECT 1, 0, 0, 0 FROM DUAL
 WHERE NOT EXISTS (SELECT 1 FROM AUTO_DRAFT_SETTING WHERE ID = 1);

COMMIT;
