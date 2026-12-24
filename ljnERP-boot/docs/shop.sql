-- 电脑门店版，MySQL 8。仅在新建的 ljnERP 门店库执行一次，详见 docs/门店版启动.md。
-- 不搬运上游演示库存，不删除或重置原业务数据。
ALTER TABLE jsh_system_config ADD shop_alert TINYINT NOT NULL DEFAULT 1;
ALTER TABLE jsh_material ADD shop_product TINYINT NOT NULL DEFAULT 0;
ALTER TABLE jsh_supplier ADD shop_contact TINYINT NOT NULL DEFAULT 0,
  ADD shop_wechat VARCHAR(80);
ALTER TABLE jsh_depot_head
  ADD shop_kind VARCHAR(16),
  ADD shop_key VARCHAR(50),
  ADD shop_version INT NOT NULL DEFAULT 0,
  ADD shop_draft MEDIUMTEXT,
  ADD shop_void_reason VARCHAR(255),
  ADD shop_refund DECIMAL(20,2) NOT NULL DEFAULT 0,
  ADD UNIQUE KEY uk_shop_submit (tenant_id, shop_key),
  ADD INDEX ix_shop_bill (tenant_id,shop_kind,status,oper_time);
-- 入库明细就是成本批次。出库行指向来源入库行，退货用原 link_id 另指向原购销行。
ALTER TABLE jsh_depot_item
  ADD shop_lot BIGINT,
  ADD shop_left INT,
  ADD shop_returned INT NOT NULL DEFAULT 0,
  ADD shop_alt VARCHAR(100),
  ADD INDEX ix_shop_lot (tenant_id,shop_lot,id),
  ADD INDEX ix_shop_fifo (tenant_id,material_id,shop_left,id);
ALTER TABLE jsh_serial_number ADD shop_alt VARCHAR(100), ADD shop_state VARCHAR(16),
  ADD INDEX ix_shop_alt (tenant_id,shop_alt);
CREATE TABLE jsh_shop_quote (
  id BIGINT PRIMARY KEY AUTO_INCREMENT, tenant_id BIGINT NOT NULL,
  created_at DATETIME NOT NULL, details MEDIUMTEXT NOT NULL,
  INDEX ix_shop_quote (tenant_id,id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

-- 沿用原租户的默认仓和结算账户。上游演示档案不参与门店流水。
UPDATE jsh_system_config SET minus_stock_flag='0',multi_level_approval_flag='0',
  in_out_manage_flag='0',force_approval_flag='1',multi_account_flag='0',
  company_name='电脑门店',sale_agreement='感谢惠顾，欢迎再次光临'
  WHERE tenant_id=63 AND delete_flag='0';
INSERT INTO jsh_supplier (supplier,type,enabled,isystem,tenant_id,shop_contact)
  VALUES ('散客','客户',1,1,63,1);
