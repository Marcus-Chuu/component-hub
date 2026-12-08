-- 生产首次切换专用。必须先停所有后端实例并完成数据库与文件备份。
-- 清空全部应用数据，包含账号、角色、部门、分类、系统、仓库凭据和审计日志。
-- 使用 @reset-production-data.sql STOPPED_AND_BACKED_UP
-- 无 DDL、无自动提交。与 initialize-production.sql 在同一会话执行后再提交。
WHENEVER OSERROR EXIT FAILURE ROLLBACK
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET AUTOCOMMIT OFF
SET ECHO OFF
SET VERIFY OFF
SET SERVEROUTPUT ON
SET DEFINE ON
DEFINE reset_confirmation = '&1'

DECLARE
    v_confirmation VARCHAR2(100) := '&&reset_confirmation';
    v_count NUMBER;
    v_total NUMBER := 0;
    v_tables SYS.ODCIVARCHAR2LIST := SYS.ODCIVARCHAR2LIST(
        'COMPONENT_IMAGE', 'COMPONENT_TAG_REL', 'COMPONENT_VIEW_DAILY',
        'COMPONENT_PREVIEW', 'COMPONENT_DEPENDENCY', 'COMPONENT_CSS_VAR',
        'COMPONENT_METHOD', 'COMPONENT_SLOT', 'COMPONENT_EXAMPLE',
        'COMPONENT_EVENT', 'COMPONENT_PROP', 'COMPONENT', 'COMPONENT_TAG',
        'AI_PARSE_RESULT', 'AI_PARSE_SOURCE', 'AI_PARSE_TASK',
        'FILE_OBJECT', 'AUTO_DRAFT_LOG', 'AUDIT_LOG',
        'SYSTEM_REPOSITORY', 'COMPONENT_CATEGORY', 'BIZ_SYSTEM',
        'SYS_USER_ROLE', 'SYS_USER', 'SYS_ROLE', 'SYS_DEPARTMENT',
        'AUTO_DRAFT_SETTING');
BEGIN
    IF USER <> 'COMPONENT_HUB'
       OR SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA') <> USER THEN
        RAISE_APPLICATION_ERROR(-20101, 'Connect directly as COMPONENT_HUB in its own schema');
    END IF;
    IF v_confirmation <> 'STOPPED_AND_BACKED_UP' OR v_confirmation IS NULL THEN
        RAISE_APPLICATION_ERROR(-20102, 'Stop all service instances and back up first');
    END IF;

    -- 先检查表是否齐全。旧库应先完成单独的结构升级。
    FOR i IN 1 .. v_tables.COUNT LOOP
        SELECT COUNT(*) INTO v_count FROM USER_TABLES WHERE TABLE_NAME = v_tables(i);
        IF v_count <> 1 THEN
            RAISE_APPLICATION_ERROR(-20103, 'Required table missing: ' || v_tables(i));
        END IF;
    END LOOP;
    -- 在任何删除之前锁住全部目标表。争用时立即失败并回滚。
    FOR i IN 1 .. v_tables.COUNT LOOP
        EXECUTE IMMEDIATE 'LOCK TABLE ' || v_tables(i) || ' IN EXCLUSIVE MODE NOWAIT';
    END LOOP;
    FOR i IN 1 .. v_tables.COUNT LOOP
        EXECUTE IMMEDIATE 'DELETE FROM ' || v_tables(i);
        v_count := SQL%ROWCOUNT;
        v_total := v_total + v_count;
        DBMS_OUTPUT.PUT_LINE(RPAD(v_tables(i), 28) || ' deleted=' || v_count);
    END LOOP;
    INSERT INTO AUTO_DRAFT_SETTING (ID, ENABLED, CREATED_BY, UPDATED_BY)
    VALUES (1, 0, 0, 0);
    DBMS_OUTPUT.PUT_LINE('Deleted rows=' || v_total || '. Auto scan is disabled. NOT COMMITTED.');
EXCEPTION WHEN OTHERS THEN
    ROLLBACK;
    RAISE;
END;
/
UNDEFINE reset_confirmation
SET DEFINE OFF
PROMPT Run initialize-production.sql and verify-production.sql in THIS session, then COMMIT or ROLLBACK.
