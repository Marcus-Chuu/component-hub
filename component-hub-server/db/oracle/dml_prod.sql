-- 生产初始化：仅用于 ddl.sql 建立的空表，不插入演示组件、测试账号或仓库。
-- 执行前在内网副本填写管理员资料和 BCrypt 哈希，参见部署文档。
-- 密码存储为 Spring Security BCrypt（强度 10）哈希，不存储明文。
-- 自动扫描默认关闭。执行成功自动 COMMIT；失败 ROLLBACK 并退出。
-- 脚本仅用于首次初始化，检测到已有数据会终止，不覆盖已使用的账号及其密码。
WHENEVER OSERROR EXIT FAILURE ROLLBACK
WHENEVER SQLERROR EXIT FAILURE ROLLBACK
SET DEFINE OFF
SET AUTOCOMMIT OFF
SET SERVEROUTPUT ON

DECLARE
    v_employee CONSTANT VARCHAR2(64) := 'CHANGE_ME_EMPLOYEE';
    v_name CONSTANT VARCHAR2(128) := 'CHANGE_ME_NAME';
    v_dept_code CONSTANT VARCHAR2(64) := 'CHANGE_ME_DEPT_CODE';
    v_dept_name CONSTANT VARCHAR2(128) := 'CHANGE_ME_DEPT_NAME';
    v_hash CONSTANT VARCHAR2(128) := 'CHANGE_ME_BCRYPT';
    v_department_id NUMBER;
    v_admin_id NUMBER;
    v_count NUMBER;
    v_tables SYS.ODCIVARCHAR2LIST := SYS.ODCIVARCHAR2LIST(
        'SYS_DEPARTMENT', 'SYS_USER', 'SYS_ROLE', 'SYS_USER_ROLE',
        'BIZ_SYSTEM', 'COMPONENT_CATEGORY', 'COMPONENT', 'COMPONENT_PROP',
        'COMPONENT_EVENT', 'COMPONENT_EXAMPLE', 'SYSTEM_REPOSITORY',
        'FILE_OBJECT', 'AI_PARSE_TASK', 'AI_PARSE_RESULT', 'AI_PARSE_SOURCE',
        'COMPONENT_IMAGE', 'COMPONENT_TAG', 'COMPONENT_TAG_REL',
        'COMPONENT_VIEW_DAILY', 'AUDIT_LOG', 'COMPONENT_SLOT',
        'COMPONENT_METHOD', 'COMPONENT_CSS_VAR', 'COMPONENT_DEPENDENCY',
        'COMPONENT_PREVIEW', 'AUTO_DRAFT_LOG', 'AUTO_DRAFT_SETTING', 'AI_MODEL_LEASE');
BEGIN
    IF TRIM(v_employee) IS NULL OR TRIM(v_name) IS NULL OR TRIM(v_dept_code) IS NULL
       OR TRIM(v_dept_name) IS NULL OR INSTR(v_employee || v_name || v_dept_code || v_dept_name, 'CHANGE_ME') > 0
       OR v_hash IS NULL OR NOT REGEXP_LIKE(v_hash, '^[$]2[aby][$]10[$][./A-Za-z0-9]{53}$', 'c') THEN
        RAISE_APPLICATION_ERROR(-20104, 'Configure the admin, department and BCrypt hash before initialization');
    END IF;
    IF USER IN ('SYS', 'SYSTEM') OR SYS_CONTEXT('USERENV', 'CURRENT_SCHEMA') <> USER THEN
        RAISE_APPLICATION_ERROR(-20101, 'Connect directly as the application schema owner');
    END IF;
    -- 先锁定并检查全部表，任何初始化数据写入之前确认是完整空库。
    FOR i IN 1 .. v_tables.COUNT LOOP
        EXECUTE IMMEDIATE 'LOCK TABLE ' || v_tables(i) || ' IN EXCLUSIVE MODE NOWAIT';
        EXECUTE IMMEDIATE 'SELECT COUNT(*) FROM ' || v_tables(i) INTO v_count;
        IF v_count <> 0 THEN
            RAISE_APPLICATION_ERROR(-20102, 'Initialization requires empty tables: ' || v_tables(i));
        END IF;
    END LOOP;

    INSERT INTO SYS_DEPARTMENT (CODE, NAME)
    VALUES (v_dept_code, v_dept_name) RETURNING ID INTO v_department_id;

    INSERT INTO SYS_ROLE (CODE, NAME) VALUES ('ADMIN', '平台管理员');
    INSERT INTO SYS_ROLE (CODE, NAME) VALUES ('MAINTAINER', '组件维护者');
    INSERT INTO SYS_ROLE (CODE, NAME) VALUES ('USER', '普通用户');

    INSERT INTO SYS_USER (EMPLOYEE_NO, NAME, PASSWORD_HASH, DEPT_ID, PASSWORD_CHANGE_REQUIRED)
    VALUES (v_employee, v_name, v_hash, v_department_id, 1)
    RETURNING ID INTO v_admin_id;

    INSERT INTO SYS_USER_ROLE (USER_ID, ROLE_ID)
    SELECT v_admin_id, ID FROM SYS_ROLE WHERE CODE = 'ADMIN';
    IF SQL%ROWCOUNT <> 1 THEN
        RAISE_APPLICATION_ERROR(-20103, 'Expected exactly one ADMIN role');
    END IF;

    INSERT INTO AUTO_DRAFT_SETTING (ID, ENABLED, CREATED_BY, UPDATED_BY)
    VALUES (1, 0, 0, 0);

    DBMS_OUTPUT.PUT_LINE('PASS: production administrator initialized; auto scan disabled.');
EXCEPTION WHEN OTHERS THEN
    ROLLBACK;
    RAISE;
END;
/
COMMIT;

SELECT u.ID, u.EMPLOYEE_NO, u.NAME, d.NAME AS DEPARTMENT_NAME, r.CODE AS ROLE_CODE, u.STATUS
FROM SYS_USER u
JOIN SYS_DEPARTMENT d ON d.ID = u.DEPT_ID
JOIN SYS_USER_ROLE ur ON ur.USER_ID = u.ID
JOIN SYS_ROLE r ON r.ID = ur.ROLE_ID
WHERE r.CODE = 'ADMIN';
