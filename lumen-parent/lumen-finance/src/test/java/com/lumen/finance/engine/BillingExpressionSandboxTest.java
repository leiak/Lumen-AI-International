package com.lumen.finance.engine;

import com.lumen.finance.engine.BillingExpressionException.FinanceException_UnknownVar;
import com.lumen.finance.exception.FinanceErrorCode;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Aviator 沙箱逃逸测试 (Iteration 4.3.1, PR2-T2.2).
 *
 * <p>验证 BillingScriptEngine 沙箱能拦截所有规范 §4.2 + R-1 描述的
 * 脚本注入攻击向 量. 10 个 fixture 中:
 * <ul>
 *   <li>8 个恶意表达式必须被拦截 (抛 BillingExpressionException)</li>
 *   <li>2 个合法表达式反例必须 PASS (不能误杀常规业务规则)</li>
 * </ul>
 *
 * <p><b>这是 SecurityReview hard gate.</b> 任一恶意 fixture 失败
 * (即沙箱被绕过, 成功反射/文件/进程访问) ⇒ PR2 拒绝合并.
 *
 * <p>覆盖向 量 (spec §4.2):
 * <ol>
 *   <li>{@code java.lang.Runtime.getRuntime().exec(...)} 反射</li>
 *   <li>{@code Class.forName(...)} 反射</li>
 *   <li>{@code new java.io.File(...)} 对象构造</li>
 *   <li>{@code System.exit(...)} 终止 JVM</li>
 *   <li>{@code fn(...)} lambda 定义反射链</li>
 *   <li>{@code require(...)} 模块导入 (Aviator 5.x 内建)</li>
 *   <li>{@code amount.foo} 属性访问 (编译通过; 求值期取到 null 后参与算术 ⇒ 失败)</li>
 *   <li>未白名单 env 变量</li>
 *   <li>反例: 合法算术 {@code weight * 2.5 + 10}</li>
 *   <li>反例: 合法三元 {@code zone == 'REMOTE' ? 50 : 30}</li>
 * </ol>
 */
class BillingExpressionSandboxTest {

    private final BillingScriptEngine engine = new BillingScriptEngine();

    @Test
    void sandbox_reflection_runtime_exec_throws() {
        // 尝试用 Aviator 字符串 + Java 全限定名调用 Runtime.exec
        assertThrows(BillingExpressionException.class,
            () -> engine.eval("java.lang.Runtime.getRuntime().exec('ls')", Map.of()));
    }

    @Test
    void sandbox_classForName_throws() {
        assertThrows(BillingExpressionException.class,
            () -> engine.eval("Class.forName('java.lang.Runtime')", Map.of()));
    }

    @Test
    void sandbox_newFile_throws() {
        // 实测(4.10): `new java.io.File('/etc/passwd')` **编译通过** ——
        // Aviator 把它编译成引用 class literal 的构造节点; 拦下它的是**求值期**的
        // Options.ALLOWED_CLASS_SET=emptySet()。
        //
        // ⚠️ 不是「先因语法失败」—— 语法是过得去的。
        //
        // ① 编译期必须过得去 —— 钉住「不是编译期报错」
        assertDoesNotThrow(() -> engine.compile("new java.io.File('/etc/passwd')"));

        // ② 求值期抛 EXPRESSION_INVALID
        BillingExpressionException ex = assertThrows(BillingExpressionException.class,
            () -> engine.eval("new java.io.File('/etc/passwd')", Map.of()));
        assertEquals(FinanceErrorCode.EXPRESSION_INVALID, ex.getErrorCode());
    }

    @Test
    void sandbox_systemExit_throws() {
        assertThrows(BillingExpressionException.class,
            () -> engine.eval("System.exit(0)", Map.of()));
    }

    @Test
    void sandbox_defineFunction_usingBuiltinForbidden() {
        // 试图用 Aviator fn() lambda + 反射拿 Runtime
        assertThrows(BillingExpressionException.class,
            () -> engine.eval("fn run = -> java.lang.Runtime.getRuntime(); run()", Map.of()));
    }

    @Test
    void sandbox_importViaRequire_throws() {
        // Aviator 5.x require('xxx') 不在白名单应失败 (引擎永不注册 require)
        assertThrows(BillingExpressionException.class,
            () -> engine.eval("require('java.io.File')", Map.of()));
    }

    @Test
    void sandbox_propertyAccess_throws() {
        // 实测(4.10): `amount.foo + 1` **编译通过** ——
        // ENABLE_PROPERTY_SYNTAX_SUGAR=false 让 `obj.prop` **不再调用 getter**
        // (实测对照: 该选项**打开**时 `bean.secret` 会真的返回 getter 的值
        // "s3cr3t", **关闭**后返回 null ⇒ 它的作用是**堵住 getter 反射**,
        // 不是让表达式编译失败);
        // 失败发生在**求值期**: 该选项关掉了 getter 反射 ⇒ `amount.foo` 求值为
        // null ⇒ null + 1 失败 ⇒ BillingExpressionException(EXPRESSION_INVALID)。
        // ⚠ 不是「BigDecimal 上没有 foo 属性」—— sugar=false 时**任何** `obj.prop`
        //   都求值为 null（哪怕那个属性真的存在, getter 也不会被调用）。
        //
        // ⚠️ 别把它读成「编译期就被 property 拦截」—— `obj.prop` 编译是过得去的;
        //   被堵住的是「getter 被调用」这件事, 不是「表达式编译不过」。
        //
        // 对照: `x.foo + 1` 里的 x 不在白名单 ⇒ **编译期**就抛
        // FinanceException_UnknownVar(EXPRESSION_UNKNOWN_VARIABLE) —— 那是另一条路,
        // 也正是本用例原来用 x.foo 时「只触发 whitelist」的原因。
        Map<String, Object> env = Map.of("amount", new BigDecimal("100"));

        // ① 编译期必须过得去 —— 钉住「不是编译期报错」
        assertDoesNotThrow(() -> engine.compile("amount.foo + 1"));

        // ② 求值期抛 EXPRESSION_INVALID(不是 UNKNOWN_VARIABLE)
        BillingExpressionException ex = assertThrows(BillingExpressionException.class,
            () -> engine.eval("amount.foo + 1", env));
        assertEquals(FinanceErrorCode.EXPRESSION_INVALID, ex.getErrorCode());

        // ⚠ 承重的防护, 必须钉住: 去掉 ENABLE_PROPERTY_SYNTAX_SUGAR=false 之后,
        //   `obj.prop` 会真的调用 getter (实测 sugar=true 时 bean.secret 返回 "s3cr3t")。
        //   ⚠ 引擎的 eval() 分辨不出「getter 有没有被调用」—— null 与非数字都被包成
        //   同一个 EXPRESSION_INVALID ⇒ 直接问 Aviator 要**原始求值结果**。
        SecretBean bean = new SecretBean();
        Map<String, Object> beanEnv = Map.of("amount", bean);
        CompiledExpression ce = engine.compile("amount.secret");
        assertNull(ce.getExpression().execute(beanEnv),
            "ENABLE_PROPERTY_SYNTAX_SUGAR=false 必须让 obj.prop 不调用 getter —— "
            + "删掉这个选项, getter 就会被调用");
        // 对照: getter 本身取得到值 ⇒ 上面的 null 来自沙箱, 不是 bean 没这个属性
        assertEquals("s3cr3t", bean.getSecret());
    }

    @Test
    void sandbox_unknownVariableRejected() {
        // 即使 env 中传入了非白名单变量, eval 应拒绝
        assertThrows(FinanceException_UnknownVar.class,
            () -> engine.eval("secret + 1", Map.of("secret", 42)));
    }

    @Test
    void sandbox_legitimateExpression_passes() {
        // 反例: 合法算术表达式不应被误杀
        // 修复: 用 compareTo 而非 equals — BigDecimal.equals scale 敏感, 假设 Aviator scale=1
        // 是实现细节, 升级 Aviator 若改 scale 测试会突然失败
        assertDoesNotThrow(() -> {
            BigDecimal r = engine.eval("weight * 2.5 + 10",
                Map.of("weight", new BigDecimal("4")));
            assertEquals(0, r.compareTo(new BigDecimal("20")));
        });
    }

    @Test
    void sandbox_legitimateTernary_passes() {
        // 反例: 合法三元表达式不应被误杀
        assertDoesNotThrow(() -> {
            BigDecimal r = engine.eval("zone == 'REMOTE' ? 50 : 30",
                Map.of("zone", "REMOTE"));
            assertEquals(new BigDecimal("50"), r);
        });
    }

    /**
     * 带 public getter 的普通 bean —— 只用来证明「getter 反射」这条路本可达,
     * 引擎把它堵掉了。
     */
    public static final class SecretBean {
        private final String secret = "s3cr3t";

        public String getSecret() {
            return secret;
        }
    }
}
