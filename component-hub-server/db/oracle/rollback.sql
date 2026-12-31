-- 全量重建第 1 步：删除 Component Hub 的全部表、数据和序列。
-- 表上的索引、触发器和约束随表删除；不操作其他表或数据库用户。
-- 执行前停止连接此库的全部服务并备份。Oracle DDL 隐式提交，不能用 ROLLBACK 恢复。
-- SQL*Plus / SQLcl：@rollback.sql，然后执行 @ddl.sql 和对应环境的 DML。
WHENEVER OSERROR EXIT FAILURE ROLLBACK
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET DEFINE OFF
SET SERVEROUTPUT ON

DECLARE
    PROCEDURE drop_object(p_kind VARCHAR2, p_name VARCHAR2, p_missing_code NUMBER) IS
    BEGIN
        IF p_kind = 'TABLE' THEN
            EXECUTE IMMEDIATE 'DROP TABLE ' || p_name || ' CASCADE CONSTRAINTS PURGE';
        ELSE
            EXECUTE IMMEDIATE 'DROP SEQUENCE ' || p_name;
        END IF;
        DBMS_OUTPUT.PUT_LINE('Dropped ' || p_kind || ' ' || p_name);
    EXCEPTION WHEN OTHERS THEN
        -- 只忽略对象不存在；权限不足、对象锁定等错误立即终止。
        IF SQLCODE <> p_missing_code THEN RAISE; END IF;
    END;
BEGIN
    IF USER IN ('SYS', 'SYSTEM') OR SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA') <> USER THEN
        RAISE_APPLICATION_ERROR(-20101, 'Connect directly as the application schema owner');
    END IF;

    -- 子表在前、父表在后，固定白名单避免删除同 schema 中的其他对象。
    drop_object('TABLE', 'AI_MODEL_LEASE', -942);
    drop_object('TABLE', 'AUTO_DRAFT_SETTING', -942);
    drop_object('TABLE', 'AUTO_DRAFT_LOG', -942);
    drop_object('TABLE', 'COMPONENT_PREVIEW', -942);
    drop_object('TABLE', 'COMPONENT_DEPENDENCY', -942);
    drop_object('TABLE', 'COMPONENT_CSS_VAR', -942);
    drop_object('TABLE', 'COMPONENT_METHOD', -942);
    drop_object('TABLE', 'COMPONENT_SLOT', -942);
    drop_object('TABLE', 'AUDIT_LOG', -942);
    drop_object('TABLE', 'COMPONENT_VIEW_DAILY', -942);
    drop_object('TABLE', 'COMPONENT_TAG_REL', -942);
    drop_object('TABLE', 'COMPONENT_TAG', -942);
    drop_object('TABLE', 'COMPONENT_IMAGE', -942);
    drop_object('TABLE', 'AI_PARSE_SOURCE', -942);
    drop_object('TABLE', 'AI_PARSE_RESULT', -942);
    drop_object('TABLE', 'AI_PARSE_TASK', -942);
    drop_object('TABLE', 'FILE_OBJECT', -942);
    drop_object('TABLE', 'SYSTEM_REPOSITORY', -942);
    drop_object('TABLE', 'COMPONENT_EXAMPLE', -942);
    drop_object('TABLE', 'COMPONENT_EVENT', -942);
    drop_object('TABLE', 'COMPONENT_PROP', -942);
    drop_object('TABLE', 'COMPONENT', -942);
    drop_object('TABLE', 'COMPONENT_CATEGORY', -942);
    drop_object('TABLE', 'BIZ_SYSTEM', -942);
    drop_object('TABLE', 'SYS_USER_ROLE', -942);
    drop_object('TABLE', 'SYS_ROLE', -942);
    drop_object('TABLE', 'SYS_USER', -942);
    drop_object('TABLE', 'SYS_DEPARTMENT', -942);

    drop_object('SEQUENCE', 'SEQ_SYS_DEPARTMENT', -2289);
    drop_object('SEQUENCE', 'SEQ_SYS_USER', -2289);
    drop_object('SEQUENCE', 'SEQ_SYS_ROLE', -2289);
    drop_object('SEQUENCE', 'SEQ_SYS_USER_ROLE', -2289);
    drop_object('SEQUENCE', 'SEQ_BIZ_SYSTEM', -2289);
    drop_object('SEQUENCE', 'SEQ_COMPONENT_CATEGORY', -2289);
    drop_object('SEQUENCE', 'SEQ_COMPONENT', -2289);
    drop_object('SEQUENCE', 'SEQ_COMPONENT_PROP', -2289);
    drop_object('SEQUENCE', 'SEQ_COMPONENT_EVENT', -2289);
    drop_object('SEQUENCE', 'SEQ_COMPONENT_EXAMPLE', -2289);
    drop_object('SEQUENCE', 'SEQ_SYSTEM_REPOSITORY', -2289);
    drop_object('SEQUENCE', 'SEQ_AI_PARSE_TASK', -2289);
    drop_object('SEQUENCE', 'SEQ_AI_PARSE_RESULT', -2289);
    drop_object('SEQUENCE', 'SEQ_FILE_OBJECT', -2289);
    drop_object('SEQUENCE', 'SEQ_COMPONENT_IMAGE', -2289);
    drop_object('SEQUENCE', 'SEQ_COMPONENT_TAG', -2289);
    drop_object('SEQUENCE', 'SEQ_COMPONENT_TAG_REL', -2289);
    drop_object('SEQUENCE', 'SEQ_AI_PARSE_SOURCE', -2289);
    drop_object('SEQUENCE', 'SEQ_COMPONENT_VIEW_DAILY', -2289);
    drop_object('SEQUENCE', 'SEQ_AUDIT_LOG', -2289);
    drop_object('SEQUENCE', 'SEQ_COMPONENT_SLOT', -2289);
    drop_object('SEQUENCE', 'SEQ_COMPONENT_METHOD', -2289);
    drop_object('SEQUENCE', 'SEQ_COMPONENT_CSS_VAR', -2289);
    drop_object('SEQUENCE', 'SEQ_COMPONENT_DEPENDENCY', -2289);
    drop_object('SEQUENCE', 'SEQ_COMPONENT_PREVIEW', -2289);
    drop_object('SEQUENCE', 'SEQ_AUTO_DRAFT_LOG', -2289);
END;
/
PROMPT Application tables and sequences removed. Run ddl.sql next.
