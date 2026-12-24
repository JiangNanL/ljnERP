package com.ljn.erp.shop;

import com.alibaba.fastjson.JSON;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.util.*;

import static com.ljn.erp.shop.ShopInput.*;

/** 单店读写共用原 ERP 表。JdbcTemplate 不经过 MyBatis 租户拦截器，每条语句显式限定租户。 */
@Repository
public class ShopStore {
    final JdbcTemplate db;

    public ShopStore(JdbcTemplate db) {
        this.db = db;
    }

    // @Repository 会被异常翻译包成 CGLIB 代理，代理实例不走构造器、字段为 null，外部只能经方法取 JdbcTemplate。
    JdbcTemplate jdbc() {
        return db;
    }

    long insert(String sql, Object... args) {
        GeneratedKeyHolder keys = new GeneratedKeyHolder();
        db.update(connection -> {
            PreparedStatement ps = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < args.length; i++) ps.setObject(i + 1, args[i]);
            return ps;
        }, keys);
        return Objects.requireNonNull(keys.getKey()).longValue();
    }

    Map<String,Object> one(String sql, Object... args) {
        List<Map<String,Object>> rows = db.queryForList(sql, args);
        require(rows.size() == 1, "记录不存在或不唯一，请刷新后重试");
        return rows.get(0);
    }

    static long id(Map<String,Object> row, String field) {
        return ((Number) row.get(field)).longValue();
    }

    // 单店操作频率低，按租户串行确认，防止跨列重码、同机并发销售和超退。
    long lock(long t) {
        one("select id from jsh_system_config where tenant_id=? and delete_flag='0' for update", t);
        return id(one("select id from jsh_depot where tenant_id=? and enabled=1 and is_default=1 and delete_flag='0'", t), "id");
    }

    void log(long t, String action, String details) {
        db.update("insert into jsh_log(tenant_id,user_id,operation,content,create_time,status) values(?,?,?,?,now(),0)",
                t, t, action, details);
    }

    public Map<String,Object> load(long t) {
        Map<String,Object> data = new LinkedHashMap<>();
        data.put("settings", one("select company_name as name,sale_agreement as footer,shop_alert as alert " +
                "from jsh_system_config where tenant_id=? and delete_flag='0'", t));
        data.put("products", db.queryForList(
                "select m.id,m.name,m.brand,m.model,m.other_field1 as spec,m.other_field2 as category,m.unit," +
                "m.enable_serial_number as serial,m.enabled,e.purchase_decimal as buy,e.commodity_decimal as price," +
                "s.low_safe_stock as low,c.current_number as qty from jsh_material m " +
                "join jsh_material_extend e on e.material_id=m.id and e.tenant_id=m.tenant_id and e.default_flag='1' " +
                "join jsh_material_initial_stock s on s.material_id=m.id and s.tenant_id=m.tenant_id " +
                "join jsh_material_current_stock c on c.material_id=m.id and c.tenant_id=m.tenant_id and c.depot_id=s.depot_id " +
                "where m.tenant_id=? and m.shop_product=1 order by m.id desc", t));
        data.put("contacts", db.queryForList(
                "select id,type,supplier as name,contacts as person,phone_num as phone,shop_wechat as wechat," +
                "address,description as note,enabled,isystem as fixed from jsh_supplier " +
                "where tenant_id=? and shop_contact=1 order by id desc", t));
        data.put("machines", db.queryForList(
                "select material_id as product,serial_number as serial,shop_alt as alt,shop_state as state," +
                "in_price as cost,in_bill_no as inbound,out_bill_no as outbound,remark as note " +
                "from jsh_serial_number where tenant_id=? and shop_state is not null and delete_flag='0'", t));
        data.put("bills", db.queryForList(
                "select h.id,h.number,h.shop_key as request_key,h.shop_kind as kind,h.status,h.shop_version as version," +
                "h.shop_draft as draft_json,h.shop_void_reason as reason,h.organ_id as contact,h.remark as note," +
                "h.total_price as amount,h.change_amount as paid,h.last_debt as debt,h.shop_refund as refund," +
                "h.link_number as original_no,h.oper_time as posted,h.create_time as created,u.username as operator " +
                "from jsh_depot_head h join jsh_user u on u.id=h.creator and u.tenant_id=h.tenant_id " +
                "where h.tenant_id=? and h.shop_kind is not null order by coalesce(h.oper_time,h.create_time) desc,h.id desc", t));
        data.put("items", db.queryForList(
                "select id,header_id as bill,material_id as product,oper_number as qty,unit_price as price," +
                "purchase_unit_price as cost,sn_list as serial,shop_alt as alt,remark as note,link_id as source," +
                "shop_left as remaining,shop_returned as returned,shop_lot as lot " +
                "from jsh_depot_item where tenant_id=? and shop_lot is not null order by id", t));
        data.put("quotes", db.queryForList(
                "select id,created_at as created,details from jsh_shop_quote where tenant_id=? order by id desc", t));
        return data;
    }

    void product(long t, long depot, Product p) {
        String name = text(p.name,100), model = text(p.model,100), spec = text(p.spec,500);
        String brand = text(p.brand,100), unit = text(p.unit,20);
        require(!name.isEmpty() && !unit.isEmpty() && p.low >= 0, "请填写名称、单位及非负预警线");
        require(db.queryForObject("select count(*) from jsh_material where tenant_id=? and shop_product=1 " +
                "and name=? and brand=? and model=? and other_field1=? and id<>?", Integer.class,
                t,name,brand,model,spec,p.id)==0, "相同名称、品牌、型号和配置的商品已存在");
        if (p.id == 0) {
            p.id = insert("insert into jsh_material(tenant_id,shop_product,enable_serial_number,name) values(?,1,?,?)",
                    t, p.serial ? "1" : "0", name);
            db.update("insert into jsh_material_extend(tenant_id,material_id,bar_code,default_flag,create_time) values(?,?,?,'1',now())",
                    t,p.id,"PC-" + p.id);
            db.update("insert into jsh_material_initial_stock(tenant_id,material_id,depot_id,number) values(?,?,?,0)",t,p.id,depot);
            db.update("insert into jsh_material_current_stock(tenant_id,material_id,depot_id,current_number,current_unit_price) values(?,?,?,0,0)",
                    t,p.id,depot);
        }
        Map<String,Object> current = one("select enable_serial_number from jsh_material where tenant_id=? and id=? and shop_product=1",t,p.id);
        require(p.serial == "1".equals(current.get("enable_serial_number")), "已建商品不可切换序列号模式");
        if (!p.enabled) require(id(one("select current_number from jsh_material_current_stock where tenant_id=? and material_id=?",t,p.id),
                "current_number")==0, "有库存不能停用");
        db.update("update jsh_material set name=?,brand=?,model=?,other_field1=?,other_field2=?,unit=?,enabled=? where id=? and tenant_id=?",
                name,brand,model,spec,text(p.category,100),unit,p.enabled,p.id,t);
        db.update("update jsh_material_extend set purchase_decimal=?,commodity_decimal=?,commodity_unit=? where tenant_id=? and material_id=?",
                money(p.buy),money(p.price),unit,t,p.id);
        db.update("update jsh_material_initial_stock set low_safe_stock=? where tenant_id=? and material_id=?",p.low,t,p.id);
    }

    long contact(long t, Contact p) {
        String name = text(p.name,100);
        require(!name.isEmpty() && ("供应商".equals(p.type) || "客户".equals(p.type)), "往来单位名称或类型无效");
        require(db.queryForObject("select count(*) from jsh_supplier where tenant_id=? and shop_contact=1 and type=? and supplier=? and id<>?",
                Integer.class,t,p.type,name,p.id)==0, "同名往来单位已存在");
        if (p.id==0) p.id = insert("insert into jsh_supplier(tenant_id,type,supplier,creator,isystem,shop_contact) values(?,?,?,?,0,1)",
                t,p.type,name,t);
        require(db.update("update jsh_supplier set supplier=?,contacts=?,phone_num=?,shop_wechat=?,address=?,description=?,enabled=? " +
                "where tenant_id=? and id=? and type=? and shop_contact=1 and isystem=0",
                name,text(p.person,100),text(p.phone,30),text(p.wechat,80),text(p.address,100),text(p.note,500),
                p.enabled,t,p.id,p.type)==1, "散客不可修改，或联系人不存在");
        return p.id;
    }

    void settings(long t, Settings p) {
        require(!text(p.name,50).isEmpty(), "请填写店名");
        db.update("update jsh_system_config set company_name=?,sale_agreement=?,shop_alert=? where tenant_id=? and delete_flag='0'",
                p.name.trim(),text(p.footer,500),p.alert,t);
    }

    void quote(long t, Quote q) {
        require(!text(q.title,100).isEmpty() && q.parts!=null && !q.parts.isEmpty(), "请填写核价名称和配件");
        money(q.bid);
        money(q.fee);
        for (Part p : q.parts) {
            require(!text(p.name,100).isEmpty() && p.qty>0, "请填写配件名称和正整数数量");
            money(p.price);
        }
        db.update("insert into jsh_shop_quote(tenant_id,created_at,details) values(?,now(),?)",t,JSON.toJSONString(q));
    }
}
