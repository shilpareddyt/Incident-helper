-- One-time setup. Run as SYSDBA before schema.sql.
-- The Oracle Free "lite" image has no user tablespace, so APPUSER defaults to SYSTEM
-- with no quota and every insert fails with ORA-01950.

ALTER SESSION SET CONTAINER = FREEPDB1;

CREATE TABLESPACE IF NOT EXISTS app_data
    DATAFILE '/opt/oracle/oradata/FREE/FREEPDB1/app_data01.dbf'
    SIZE 50M AUTOEXTEND ON NEXT 50M MAXSIZE 2G;

ALTER USER appuser DEFAULT TABLESPACE app_data QUOTA UNLIMITED ON app_data;
