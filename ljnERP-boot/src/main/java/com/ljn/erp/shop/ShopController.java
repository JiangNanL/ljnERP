package com.ljn.erp.shop;

import com.ljn.erp.datasource.entities.User;
import com.ljn.erp.service.UserService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.http.*;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.nio.file.*;
import java.util.*;

import static com.ljn.erp.shop.ShopInput.*;

@RestController
@RequestMapping("/shop")
@Transactional(isolation = Isolation.READ_COMMITTED, rollbackFor = Exception.class)
public class ShopController {
    private final ShopStore store;
    private final UserService users;

    @Value("${shop.owner-id:63}")
    private long owner;

    @Value("${shop.backup-file:}")
    private String backup;

    public ShopController(ShopStore store, UserService users) {
        this.store = store;
        this.users = users;
    }

    private long tenant() throws Exception {
        User u = users.getCurrentUser();
        require(u!=null && Long.valueOf(owner).equals(u.getId()) && u.getId().equals(u.getTenantId())
                && u.getStatus()!=null && u.getStatus()==0 && "0".equals(u.getDeleteFlag()),"仅限当前门店店主使用");
        return owner;
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public Map<String,String> invalid(IllegalArgumentException e) {
        return Collections.singletonMap("error",e.getMessage());
    }

    @GetMapping("/state")
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String,Object> state() throws Exception {
        long t = tenant();
        Map<String,Object> result = store.load(t);
        result.put("backupReady",!backup.isEmpty() && Files.isRegularFile(Paths.get(backup), LinkOption.NOFOLLOW_LINKS));
        return result;
    }

    @PostMapping("/products")
    public List<Long> products(@RequestBody List<Product> rows) throws Exception {
        long t = tenant(), depot = store.lock(t);
        require(!rows.isEmpty(),"未收到商品");
        List<Long> ids = new ArrayList<>();
        for (Product p : rows) {
            try {
                store.product(t,depot,p);
                ids.add(p.id);
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("第 "+(ids.size()+1)+" 条商品："+e.getMessage());
            }
        }
        store.log(t,"保存商品",ids.size()+" 条");
        return ids;
    }

    @PostMapping("/contact")
    public long contact(@RequestBody Contact contact) throws Exception {
        long t = tenant();
        store.lock(t);
        return store.contact(t,contact);
    }

    @PostMapping("/settings")
    public boolean settings(@RequestBody Settings settings) throws Exception {
        long t = tenant();
        store.lock(t);
        store.settings(t,settings);
        return true;
    }

    @PostMapping("/quote")
    public boolean quote(@RequestBody Quote quote) throws Exception {
        store.quote(tenant(),quote);
        return true;
    }

    @PostMapping("/bill")
    public Map<String,String> save(@RequestBody Bill bill) throws Exception {
        long t = tenant();
        return Collections.singletonMap("number",new ShopTrade(store,t,store.lock(t)).save(bill));
    }

    @PostMapping("/bill/{id}/void")
    public boolean cancel(@PathVariable("id") long id,@RequestBody Map<String,String> p) throws Exception {
        long t = tenant();
        new ShopTrade(store,t,store.lock(t)).cancel(id,p.get("reason"));
        return true;
    }

    @GetMapping("/backup")
    public ResponseEntity<FileSystemResource> backup() throws Exception {
        tenant();
        Path file = Paths.get(backup);
        if (backup.isEmpty() || !file.isAbsolute() || !Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS)
                || Files.size(file)==0) return ResponseEntity.notFound().build();
        String name = file.toString().endsWith(".gz") ? "shop.sql.gz" : "shop.sql";
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename="+name)
                .contentType(MediaType.APPLICATION_OCTET_STREAM).body(new FileSystemResource(file.toFile()));
    }
}
