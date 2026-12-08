-- 仅用于刚清理完、尚未开始新测试的数据库；恢复前先还原对应上传文件备份。
-- 使用：@restore-test-business-data.sql BK1008A_
WHENEVER OSERROR EXIT FAILURE ROLLBACK
WHENEVER SQLERROR EXIT SQL.SQLCODE ROLLBACK
SET SERVEROUTPUT ON
DEFINE backup_prefix = '&1'
DECLARE
    v_prefix VARCHAR2(10) := UPPER('&&backup_prefix');
    v_count NUMBER;
    v_tables SYS.ODCIVARCHAR2LIST := SYS.ODCIVARCHAR2LIST(
        'FILE_OBJECT', 'AI_PARSE_TASK', 'AI_PARSE_SOURCE', 'AI_PARSE_RESULT',
        'COMPONENT_TAG', 'COMPONENT', 'COMPONENT_PROP', 'COMPONENT_EVENT',
        'COMPONENT_EXAMPLE', 'COMPONENT_SLOT', 'COMPONENT_METHOD',
        'COMPONENT_CSS_VAR', 'COMPONENT_DEPENDENCY', 'COMPONENT_PREVIEW',
        'COMPONENT_VIEW_DAILY', 'COMPONENT_TAG_REL', 'COMPONENT_IMAGE', 'AUTO_DRAFT_LOG');
BEGIN
    IF USER <> 'COMPONENT_HUB' OR NOT REGEXP_LIKE(v_prefix, '^[A-Z][A-Z0-9_]{1,9}$') THEN
        RAISE_APPLICATION_ERROR(-20001, 'Invalid schema or backup prefix');
    END IF;
    FOR i IN 1 .. v_tables.COUNT LOOP
        EXECUTE IMMEDIATE 'LOCK TABLE ' || v_tables(i) || ' IN EXCLUSIVE MODE NOWAIT';
        EXECUTE IMMEDIATE 'SELECT COUNT(*) FROM ' || v_tables(i) INTO v_count;
        IF v_count > 0 THEN
            RAISE_APPLICATION_ERROR(-20006, 'New data exists. Refusing to overwrite: ' || v_tables(i));
        END IF;
    END LOOP;
    LOCK TABLE AUDIT_LOG IN EXCLUSIVE MODE NOWAIT;
    FOR i IN 1 .. v_tables.COUNT LOOP
        EXECUTE IMMEDIATE 'INSERT INTO ' || v_tables(i) || ' SELECT * FROM ' || v_prefix || v_tables(i);
        DBMS_OUTPUT.PUT_LINE('RESTORE ' || v_tables(i) || ': ' || SQL%ROWCOUNT);
    END LOOP;
    EXECUTE IMMEDIATE 'INSERT INTO AUDIT_LOG SELECT * FROM ' || v_prefix || 'AUDIT_LOG'
        || ' WHERE TARGET_TYPE IN (''COMPONENT'', ''AI_PARSE_TASK'', ''FILE_OBJECT'')';
    COMMIT;
EXCEPTION WHEN OTHERS THEN
    ROLLBACK;
    RAISE;
END;
/
UNDEFINE backup_prefix
