-- 仅限本地测试库：保留账号、角色、部门、系统、分类和仓库配置。
-- 使用：@reset-test-business-data.sql BK1008A_
-- 必须先暂停人工操作/自动草稿任务。运行中的 AI 任务或锁冲突会中止清理。
-- 备份表名为参数前缀 + 原表名；备份与 DELETE 在同一事务提交，不重置序列。
WHENEVER OSERROR EXIT FAILURE ROLLBACK
WHENEVER SQLERROR EXIT SQL.SQLCODE ROLLBACK
SET SERVEROUTPUT ON
SET DEFINE ON
DEFINE backup_prefix = '&1'

DECLARE
    v_prefix VARCHAR2(10) := UPPER('&&backup_prefix');
    v_count NUMBER;
    v_tables SYS.ODCIVARCHAR2LIST := SYS.ODCIVARCHAR2LIST(
        'COMPONENT_IMAGE', 'COMPONENT_TAG_REL', 'COMPONENT_VIEW_DAILY',
        'COMPONENT_PREVIEW', 'COMPONENT_DEPENDENCY', 'COMPONENT_CSS_VAR',
        'COMPONENT_METHOD', 'COMPONENT_SLOT', 'COMPONENT_EXAMPLE',
        'COMPONENT_EVENT', 'COMPONENT_PROP', 'COMPONENT', 'COMPONENT_TAG',
        'AI_PARSE_RESULT', 'AI_PARSE_SOURCE', 'AI_PARSE_TASK',
        'FILE_OBJECT', 'AUTO_DRAFT_LOG', 'AUDIT_LOG');
BEGIN
    IF USER <> 'COMPONENT_HUB' THEN
        RAISE_APPLICATION_ERROR(-20001, 'Only the COMPONENT_HUB test schema is allowed');
    END IF;
    IF NOT REGEXP_LIKE(v_prefix, '^[A-Z][A-Z0-9_]{1,9}$') THEN
        RAISE_APPLICATION_ERROR(-20002, 'Invalid backup prefix');
    END IF;
    SELECT COUNT(*) INTO v_count FROM AI_PARSE_TASK WHERE STATUS IN ('PENDING', 'RUNNING');
    IF v_count > 0 THEN
        RAISE_APPLICATION_ERROR(-20003, 'Active AI tasks exist. Finish or cancel them before reset');
    END IF;
    -- 完整预检，避免重复运行覆盖已有备份。
    FOR i IN 1 .. v_tables.COUNT LOOP
        SELECT COUNT(*) INTO v_count FROM USER_TABLES WHERE TABLE_NAME = v_tables(i);
        IF v_count <> 1 OR LENGTH(v_prefix || v_tables(i)) > 30 THEN
            RAISE_APPLICATION_ERROR(-20004, 'Missing table or backup name too long: ' || v_tables(i));
        END IF;
        SELECT COUNT(*) INTO v_count FROM USER_TABLES WHERE TABLE_NAME = v_prefix || v_tables(i);
        IF v_count > 0 THEN
            RAISE_APPLICATION_ERROR(-20005, 'Backup already exists: ' || v_prefix || v_tables(i));
        END IF;
    END LOOP;
    -- Oracle DDL 自动提交：先只建空表，尚不删除任何数据。
    FOR i IN 1 .. v_tables.COUNT LOOP
        EXECUTE IMMEDIATE 'CREATE TABLE ' || v_prefix || v_tables(i)
            || ' AS SELECT * FROM ' || v_tables(i) || ' WHERE 1=0';
    END LOOP;
    -- 锁住所有业务表，再事务内备份；失败时备份行与删除一起回滚。
    FOR i IN 1 .. v_tables.COUNT LOOP
        EXECUTE IMMEDIATE 'LOCK TABLE ' || v_tables(i) || ' IN EXCLUSIVE MODE NOWAIT';
    END LOOP;
    SELECT COUNT(*) INTO v_count FROM AI_PARSE_TASK WHERE STATUS IN ('PENDING', 'RUNNING');
    IF v_count > 0 THEN
        RAISE_APPLICATION_ERROR(-20003, 'AI task started during reset. Aborting');
    END IF;
    FOR i IN 1 .. v_tables.COUNT LOOP
        EXECUTE IMMEDIATE 'INSERT INTO ' || v_prefix || v_tables(i) || ' SELECT * FROM ' || v_tables(i);
        DBMS_OUTPUT.PUT_LINE('BACKUP ' || v_tables(i) || ': ' || SQL%ROWCOUNT);
    END LOOP;
    FOR i IN 1 .. v_tables.COUNT LOOP
        IF v_tables(i) = 'AUDIT_LOG' THEN
            EXECUTE IMMEDIATE 'DELETE FROM AUDIT_LOG WHERE TARGET_TYPE IN (''COMPONENT'', ''AI_PARSE_TASK'', ''FILE_OBJECT'')';
        ELSE
            EXECUTE IMMEDIATE 'DELETE FROM ' || v_tables(i);
        END IF;
        DBMS_OUTPUT.PUT_LINE('DELETE ' || v_tables(i) || ': ' || SQL%ROWCOUNT);
    END LOOP;
    COMMIT;
    DBMS_OUTPUT.PUT_LINE('DONE. Accounts and base configuration preserved. Backup prefix: ' || v_prefix);
EXCEPTION WHEN OTHERS THEN
    ROLLBACK;
    RAISE;
END;
/
UNDEFINE backup_prefix
