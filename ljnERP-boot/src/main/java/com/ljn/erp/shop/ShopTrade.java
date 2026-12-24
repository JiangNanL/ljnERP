package com.ljn.erp.shop;

import com.alibaba.fastjson.JSON;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.*;

import static com.ljn.erp.shop.ShopInput.*;
import static com.ljn.erp.shop.ShopStore.id;
import static java.math.BigDecimal.ZERO;

/** 每次请求一个实例，外层事务持有当前门店的行锁。 */
final class ShopTrade {
    private final ShopStore store;
    private final JdbcTemplate db;
    private final long tenant, depot;
    private long head;
    private String number, kind;
    private BigDecimal total = ZERO;
    private final Set<Long> affected = new HashSet<>();

    ShopTrade(ShopStore store, long tenant, long depot) {
        this.store = store;
        this.db = store.jdbc();
        this.tenant = tenant;
        this.depot = depot;
    }

    String save(Bill b) {
        kind = b.kind;
        require(Arrays.asList("采购","销售","销退","采退","期初","调整","盘点").contains(kind), "单据类型错误");
        require(b.key!=null && b.key.matches("[a-zA-Z0-9-]{16,48}"), "缺少请求编号");
        require(b.lines!=null && !b.lines.isEmpty(), "请添加明细");
        boolean purchase = "采购".equals(kind), sale = "销售".equals(kind);
        boolean returning = "销退".equals(kind) || "采退".equals(kind);
        require(!b.draft || sale || purchase, "只有购销单可暂存");
        List<Map<String,Object>> existing = db.queryForList(
                "select id,number,shop_kind,status,shop_version from jsh_depot_head where tenant_id=? and shop_key=?",tenant,b.key);
        if (!existing.isEmpty()) {
            Map<String,Object> old = existing.get(0);
            require(kind.equals(old.get("shop_kind")), "请求编号与单据类型不符");
            if ("1".equals(old.get("status")) && !b.draft) return old.get("number").toString();
            require("0".equals(old.get("status")) && id(old,"shop_version")==b.version,"单据已变更，请刷新");
            head = id(old,"id");
            number = old.get("number").toString();
        } else {
            require(b.version==0, "草稿不存在");
            number = "MD" + UUID.randomUUID().toString().replace("-","").substring(0,16).toUpperCase(Locale.ROOT);
            head = store.insert("insert into jsh_depot_head(tenant_id,creator,shop_kind,shop_key,number,default_number," +
                    "create_time,status) values(?,?,?,?,?,?,now(),'0')",tenant,tenant,kind,b.key,number,number);
        }
        Map<String,Object> original = null;
        if (returning) {
            original = store.one("select number,organ_id,last_debt from jsh_depot_head where tenant_id=? and id=? and status='1' and shop_kind=?",
                    tenant,b.original,"销退".equals(kind) ? "销售" : "采购");
            b.contact = id(original,"organ_id");
        } else if (sale || purchase) {
            store.one("select id from jsh_supplier where tenant_id=? and id=? and type=? and enabled=1 and shop_contact=1",
                    tenant,b.contact,sale ? "客户" : "供应商");
        } else {
            b.contact = 0;
            if (!"期初".equals(kind)) require(!text(b.note,500).isEmpty(),"请填写盘点或调整原因");
        }
        db.update("update jsh_depot_head set organ_id=?,remark=?,shop_version=shop_version+1,shop_draft=? where tenant_id=? and id=?",
                b.contact==0 ? null : b.contact,text(b.note,500),b.draft ? JSON.toJSONString(b) : null,tenant,head);
        if (b.draft) return number;

        int row = 0;
        for (Line line : b.lines) {
            row++;
            try {
                require(line!=null, "空明细");
                Map<String,Object> product = store.one("select m.enable_serial_number,m.unit,m.enabled,e.id as ext " +
                        "from jsh_material m join jsh_material_extend e on e.material_id=m.id and e.tenant_id=m.tenant_id " +
                        "where m.id=? and m.tenant_id=? and m.shop_product=1 and e.default_flag='1' and (m.enabled=1 or ?=1)",
                        line.product,tenant,returning ? 1 : 0);
                boolean serial = "1".equals(product.get("enable_serial_number"));
                if ("盘点".equals(kind)) {
                    require(affected.add(line.product), "盘点商品重复");
                    count(line,product,serial);
                } else {
                    affected.add(line.product);
                    require(line.qty>0 || ("调整".equals(kind) && line.qty<0), "数量必须为正，负数仅用于调出");
                    boolean inbound = purchase || "期初".equals(kind) || ("调整".equals(kind) && line.qty>0);
                    require(line.qty>=-1000000 && line.qty<=1000000,"单行数量过大");
                    line.qty = Math.abs(line.qty);
                    line.serial = code(line.serial);
                    line.alt = code(line.alt);
                    require(serial ? line.qty==1 && !line.serial.isEmpty() : line.serial.isEmpty() && line.alt.isEmpty(),
                            serial ? "整机每行一台，必填序列号" : "普通配件不能填写机器码");
                    if (returning) giveBack(line,b.original,product);
                    else if (inbound) receive(line,product);
                    else issue(line,product);
                }
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("第 " + row + " 行：" + e.getMessage());
            }
        }
        refreshBalances();
        BigDecimal paid = sale ? money(b.paid) : ZERO;
        require(paid.compareTo(total)<=0,"已收金额超过成交金额");
        BigDecimal due = sale ? total.subtract(paid) : ZERO;
        BigDecimal refund = ZERO;
        if ("销退".equals(kind)) {
            BigDecimal debt = (BigDecimal) original.get("last_debt");
            BigDecimal offset = debt.min(total);
            refund = total.subtract(offset);
            db.update("update jsh_depot_head set last_debt=last_debt-? where id=? and tenant_id=?",offset,b.original,tenant);
        }
        boolean in = purchase || "销退".equals(kind) || "期初".equals(kind);
        String type = ("调整".equals(kind)||"盘点".equals(kind)) ? "其它" : (in ? "入库" : "出库");
        db.update("update jsh_depot_head set status='1',oper_time=now(),type=?,sub_type=?,total_price=?,change_amount=?," +
                "debt=?,last_debt=?,shop_refund=?,link_number=?,account_id=(select id from jsh_account where tenant_id=? " +
                "and enabled=1 and is_default=1 and delete_flag='0') where id=? and tenant_id=?",
                type,"销退".equals(kind)?"销售退货":"采退".equals(kind)?"采购退货":kind,total,paid,due,due,refund,
                original==null ? null : original.get("number"),tenant,head,tenant);
        store.log(tenant,"确认"+kind,number);
        return number;
    }

    private void receive(Line line, Map<String,Object> p) {
        BigDecimal cost = money(line.price);
        if (!line.serial.isEmpty()) {
            require(!line.serial.equals(line.alt),"主码和第二码相同");
            require(db.queryForObject("select count(*) from jsh_serial_number where tenant_id=? and delete_flag='0' " +
                    "and (serial_number in (?,?) or shop_alt in (?,?))",Integer.class,
                    tenant,line.serial,emptyNull(line.alt),line.serial,emptyNull(line.alt))==0, "编码已登记，退货请选原单");
            db.update("insert into jsh_serial_number(tenant_id,material_id,depot_id,serial_number,shop_alt,in_price,in_bill_no," +
                    "shop_state,is_sell,creator,create_time,remark) values(?,?,?,?,?,?,?,'在库','0',?,now(),?)",
                    tenant,line.product,depot,line.serial,emptyNull(line.alt),cost,number,tenant,text(line.note,500));
        }
        long lot = item(line,p,line.qty,cost,cost,null,null);
        db.update("update jsh_depot_item set shop_lot=id,shop_left=? where tenant_id=? and id=?",line.qty,tenant,lot);
    }

    private String emptyNull(String s) {
        return s==null || s.isEmpty() ? null : s;
    }

    private long item(Line line, Map<String,Object> p, int qty, BigDecimal price, BigDecimal cost, Long lot, Long source) {
        BigDecimal amount = price.multiply(BigDecimal.valueOf(qty));
        total = total.add(amount);
        return store.insert("insert into jsh_depot_item(tenant_id,header_id,material_id,material_extend_id,material_unit,depot_id," +
                "oper_number,basic_number,unit_price,purchase_unit_price,all_price,sn_list,shop_alt,remark,shop_lot,link_id) " +
                "values(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",tenant,head,line.product,id(p,"ext"),p.get("unit"),depot,
                qty,qty,price,cost,amount,emptyNull(line.serial),emptyNull(line.alt),text(line.note,500),lot,source);
    }

    private void machine(String serial, String state, String bill) {
        if (serial==null || serial.isEmpty()) return;
        require(db.update("update jsh_serial_number set shop_state=?,out_bill_no=?,is_sell=?,update_time=now(),updater=? " +
                "where tenant_id=? and serial_number=? and shop_state is not null and delete_flag='0'",
                state,bill,"在库".equals(state)?"0":"1",tenant,tenant,serial)==1,"找不到唯一机器");
    }

    private void issue(Line line, Map<String,Object> p) {
        boolean sale = "销售".equals(kind);
        List<Map<String,Object>> lots = db.queryForList("select id,shop_left,sn_list,shop_alt,unit_price from jsh_depot_item " +
                "where tenant_id=? and depot_id=? and material_id=? and shop_left>0 " +
                "and ((sn_list is null and ?='') or sn_list=? or shop_alt=?) order by id",
                tenant,depot,line.product,line.serial,line.serial,line.serial);
        int need = line.qty;
        for (Map<String,Object> lot : lots) {
            int used = Math.min(need,(int)id(lot,"shop_left"));
            long lotId = id(lot,"id");
            BigDecimal cost = (BigDecimal) lot.get("unit_price");
            line.serial = (String)lot.get("sn_list");
            line.alt = (String)lot.get("shop_alt");
            item(line,p,used,sale ? money(line.price) : cost,cost,lotId,null);
            changeLot(lotId,-used);
            machine(line.serial,sale ? "已售" : "盘点".equals(kind) ? "盘亏" : "已调出",number);
            need -= used;
            if (need==0) break;
        }
        require(need==0,"库存不足、编码不匹配或机器已出库");
    }

    private void changeLot(long lot, int delta) {
        require(db.update("update jsh_depot_item set shop_left=shop_left+? where tenant_id=? and id=? " +
                "and shop_left+? between 0 and oper_number",delta,tenant,lot,delta)==1,"原批次可用数量不足");
    }

    private void giveBack(Line line, long original, Map<String,Object> p) {
        Map<String,Object> src = store.one("select * from jsh_depot_item where tenant_id=? and id=? and header_id=? " +
                "and material_id=? and oper_number-shop_returned>=?",tenant,line.source,original,line.product,line.qty);
        boolean customer = "销退".equals(kind);
        long lot = id(src,"shop_lot");
        String sn = (String)src.get("sn_list");
        if (sn!=null) {
            require(sn.equals(line.serial),"必须选择原单机器");
            if (customer) store.one("select id from jsh_serial_number where tenant_id=? and serial_number=? and shop_state='已售' " +
                    "and out_bill_no=(select number from jsh_depot_head where tenant_id=? and id=?) and delete_flag='0'",
                    tenant,sn,tenant,original);
        }
        line.alt = (String)src.get("shop_alt");
        changeLot(lot,customer ? line.qty : -line.qty);
        db.update("update jsh_depot_item set shop_returned=shop_returned+? where tenant_id=? and id=?",line.qty,tenant,line.source);
        item(line,p,line.qty,(BigDecimal)src.get("unit_price"),(BigDecimal)src.get("purchase_unit_price"),lot,line.source);
        machine(sn,customer ? "在库" : "已退供",customer ? null : number);
    }

    private void count(Line line, Map<String,Object> p, boolean serial) {
        require(line.qty>=0 && line.qty<=1000000 && line.expected!=null, "实盘数量或账面快照无效");
        int stock = db.queryForObject("select current_number from jsh_material_current_stock where tenant_id=? and depot_id=? and material_id=?",
                Integer.class,tenant,depot,line.product);
        require(stock==line.expected,"盘点期间库存已变动，请重新盘点");
        line.serial = line.alt = "";
        if (!serial) {
            int diff = line.qty-stock;
            line.qty = Math.abs(diff);
            if (diff>0) receive(line,p);
            else if (diff<0) issue(line,p);
            return;
        }
        Map<String,String> known = new HashMap<>();
        Set<String> before = new HashSet<>(), actual = new HashSet<>();
        for (Map<String,Object> m : db.queryForList("select serial_number,shop_alt from jsh_serial_number " +
                "where tenant_id=? and material_id=? and depot_id=? and shop_state='在库' and delete_flag='0'",tenant,line.product,depot)) {
            String sn = (String)m.get("serial_number");
            known.put(sn,sn);
            before.add(sn);
            if (m.get("shop_alt")!=null) known.put((String)m.get("shop_alt"),sn);
        }
        require(line.expectedCodes!=null && before.equals(new HashSet<>(line.expectedCodes)), "在库机器已变化，请刷新");
        require(line.codes!=null && line.codes.size()==line.qty, "实盘数量与编码数不符");
        for (String raw : line.codes) {
            String s = code(raw);
            require(!s.isEmpty() && actual.add(known.getOrDefault(s,s)), "盘点码为空或重复");
        }
        line.qty = 1;
        for (String sn : before) if (!actual.contains(sn)) {
            line.serial = sn;
            issue(line,p);
        }
        for (String sn : actual) if (!before.contains(sn)) {
            line.serial = sn;
            line.alt = "";
            receive(line,p);
        }
    }

    private void refreshBalances() {
        for (long product : affected) {
            Map<String,Object> row = store.one("select coalesce(sum(shop_left),0) as qty,coalesce(sum(shop_left*unit_price),0) as cost " +
                    "from jsh_depot_item where tenant_id=? and material_id=? and depot_id=? and shop_left>0",tenant,product,depot);
            long qty = id(row,"qty");
            BigDecimal cost = (BigDecimal)row.get("cost");
            BigDecimal average = qty==0 ? ZERO : cost.divide(BigDecimal.valueOf(qty),6,java.math.RoundingMode.HALF_UP);
            db.update("update jsh_material_current_stock set current_number=?,current_unit_price=? " +
                    "where tenant_id=? and depot_id=? and material_id=?",qty,average,tenant,depot,product);
        }
    }

    void cancel(long bill, String reason) {
        require(!text(reason,255).isEmpty(),"请填写作废原因");
        Map<String,Object> h = store.one("select * from jsh_depot_head where tenant_id=? and id=? and shop_kind is not null and status='1'",
                tenant,bill);
        kind = (String)h.get("shop_kind");
        number = (String)h.get("number");
        require(db.queryForObject("select count(*) from jsh_depot_head where tenant_id=? and link_number=? and status='1'",
                Integer.class,tenant,number)==0, "已有退货，不能作废");
        boolean customer = "销退".equals(kind);
        boolean supplier = "采退".equals(kind);
        String original = (String)h.get("link_number");
        if (customer) {
            require(db.queryForObject("select count(*) from jsh_depot_head where tenant_id=? and link_number=? and status='1' " +
                    "and id>?",Integer.class,tenant,original,bill)==0, "请先处理后续退货");
            BigDecimal offset = ((BigDecimal)h.get("total_price")).subtract((BigDecimal)h.get("shop_refund"));
            db.update("update jsh_depot_head set last_debt=last_debt+? where tenant_id=? and number=?",offset,tenant,original);
        }
        for (Map<String,Object> row : db.queryForList("select * from jsh_depot_item where header_id=? and tenant_id=? order by id desc",bill,tenant)) {
            long lot = id(row,"shop_lot");
            affected.add(id(row,"material_id"));
            require(db.queryForObject("select count(*) from jsh_depot_item i join jsh_depot_head h on h.id=i.header_id " +
                    "and h.tenant_id=i.tenant_id where i.tenant_id=? and i.shop_lot=? and i.id>? and h.id<>? and h.status='1'",
                    Integer.class,tenant,lot,id(row,"id"),bill)==0, "同一机器或批次已有后续变动，不能作废");
            int qty = (int)id(row,"oper_number");
            String sn = (String)row.get("sn_list");
            if (id(row,"id")==lot) {
                changeLot(lot,-qty);
                if (sn!=null) db.update("update jsh_serial_number set delete_flag='1' where tenant_id=? and in_bill_no=? and serial_number=?",
                        tenant,number,sn);
            } else {
                changeLot(lot,customer ? -qty : qty);
                machine(sn,customer ? "已售" : "在库",customer ? original : null);
            }
            if (customer || supplier) db.update("update jsh_depot_item set shop_returned=shop_returned-? where id=? and tenant_id=?",
                    qty,row.get("link_id"),tenant);
        }
        db.update("update jsh_depot_head set status='8',shop_void_reason=? where tenant_id=? and id=?",reason,tenant,bill);
        refreshBalances();
        store.log(tenant,"作废"+kind,number+" "+reason);
    }
}
