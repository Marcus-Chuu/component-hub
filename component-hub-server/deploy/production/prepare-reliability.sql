-- Run once per release while ALL Hub instances are stopped. Does not reset data.
-- Repeatable column additions for existing schemas; fresh ddl.sql already includes them.
WHENEVER SQLERROR EXIT SQL.SQLCODE ROLLBACK
WHENEVER OSERROR EXIT FAILURE ROLLBACK
SET SERVEROUTPUT ON
SET DEFINE OFF
ALTER SESSION SET DDL_LOCK_TIMEOUT=10;
DECLARE
    PROCEDURE add_column(p_table VARCHAR2, p_column VARCHAR2, p_type VARCHAR2) IS
        v_count NUMBER;
    BEGIN
        SELECT COUNT(*) INTO v_count FROM USER_TAB_COLUMNS WHERE TABLE_NAME=p_table AND COLUMN_NAME=p_column;
        IF v_count=0 THEN
            EXECUTE IMMEDIATE 'ALTER TABLE '||p_table||' ADD ('||p_column||' '||p_type||')';
            DBMS_OUTPUT.PUT_LINE('Added column '||p_table||'.'||p_column);
        END IF;
    END;
BEGIN
    add_column('AI_PARSE_TASK','OWNER_TOKEN','VARCHAR2(64)');
    add_column('AI_PARSE_TASK','LEASE_UNTIL','TIMESTAMP(6)');
    add_column('AI_PARSE_TASK','ATTEMPT_COUNT','NUMBER(10) DEFAULT 0 NOT NULL');
    add_column('SYS_USER','PASSWORD_CHANGE_REQUIRED','NUMBER(1) DEFAULT 0 NOT NULL');
END;
/
DECLARE v_count NUMBER;
BEGIN
    SELECT COUNT(*) INTO v_count FROM USER_INDEXES WHERE INDEX_NAME='IDX_AI_TASK_DISPATCH';
    IF v_count=0 THEN
        EXECUTE IMMEDIATE 'CREATE INDEX IDX_AI_TASK_DISPATCH ON AI_PARSE_TASK (STATUS, DELETED, CREATED_AT)';
        DBMS_OUTPUT.PUT_LINE('Added index IDX_AI_TASK_DISPATCH');
    END IF;
END;
/
-- Keep the optional shared-model table ready, even when shared limiting is disabled.
DECLARE v_count NUMBER;
BEGIN
    SELECT COUNT(*) INTO v_count FROM USER_TABLES WHERE TABLE_NAME='AI_MODEL_LEASE';
    IF v_count=0 THEN
        EXECUTE IMMEDIATE 'CREATE TABLE AI_MODEL_LEASE (
            SCOPE_KEY VARCHAR2(128) NOT NULL,
            SLOT_NO NUMBER(4) NOT NULL,
            OWNER_ID VARCHAR2(64) NOT NULL,
            EXPIRES_AT TIMESTAMP(6) NOT NULL,
            CONSTRAINT PK_AI_MODEL_LEASE PRIMARY KEY (SCOPE_KEY, SLOT_NO),
            CONSTRAINT CK_AI_MODEL_LEASE_SLOT CHECK (SLOT_NO BETWEEN 1 AND 16))';
        DBMS_OUTPUT.PUT_LINE('Added table AI_MODEL_LEASE');
    END IF;
END;
/
COMMENT ON TABLE AI_MODEL_LEASE IS '模型调用共享配额租约；自动续约及过期回收';
COMMENT ON COLUMN AI_MODEL_LEASE.SCOPE_KEY IS '共享模型配额范围';
COMMENT ON COLUMN AI_MODEL_LEASE.SLOT_NO IS '并发槽位，从 1 开始';
COMMENT ON COLUMN AI_MODEL_LEASE.OWNER_ID IS '本次调用租约所有者';
COMMENT ON COLUMN AI_MODEL_LEASE.EXPIRES_AT IS '租约到期时间，使用数据库时间';

-- Earlier releases used longer names. Rename existing indexes without rebuilding them.
DECLARE
    PROCEDURE ensure_index(p_name VARCHAR2, p_old_name VARCHAR2, p_definition VARCHAR2) IS
        v_count NUMBER;
    BEGIN
        SELECT COUNT(*) INTO v_count FROM USER_INDEXES WHERE INDEX_NAME=p_name;
        IF v_count>0 THEN RETURN; END IF;
        SELECT COUNT(*) INTO v_count FROM USER_INDEXES WHERE INDEX_NAME=p_old_name;
        IF v_count>0 THEN
            EXECUTE IMMEDIATE 'ALTER INDEX '||p_old_name||' RENAME TO '||p_name;
            DBMS_OUTPUT.PUT_LINE('Renamed index '||p_old_name||' to '||p_name);
        ELSE
            EXECUTE IMMEDIATE 'CREATE INDEX '||p_name||' ON '||p_definition;
            DBMS_OUTPUT.PUT_LINE('Added index '||p_name);
        END IF;
    END;
BEGIN
    ensure_index('IDX_COMP_CSS_VAR_COMPONENT','IDX_COMPONENT_CSS_VAR_COMPONENT',
                 'COMPONENT_CSS_VAR (COMPONENT_ID, SORT_NO)');
    ensure_index('IDX_COMP_PREVIEW_COMPONENT','IDX_COMPONENT_PREVIEW_COMPONENT',
                 'COMPONENT_PREVIEW (COMPONENT_ID, DELETED)');
END;
/
-- Set the original bootstrap ID and hash locally if migrating an existing bootstrap account.
-- Invalidate sessions for the production bootstrap administrator. No password is changed here.
-- This checks the known bootstrap hash, so a previously changed password is not flagged.
UPDATE SYS_USER SET PASSWORD_CHANGE_REQUIRED=1, VERSION_LOCK=VERSION_LOCK+1
 WHERE EMPLOYEE_NO='CHANGE_ME_EMPLOYEE' AND DELETED=0 AND PASSWORD_CHANGE_REQUIRED=0
 AND PASSWORD_HASH='CHANGE_ME_ORIGINAL_BCRYPT';
COMMIT;
PROMPT Reliability schema ready. Apply the matching backend and frontend together.
