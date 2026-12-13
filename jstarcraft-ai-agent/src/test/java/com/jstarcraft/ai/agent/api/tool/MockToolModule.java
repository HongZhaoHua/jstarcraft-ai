package com.jstarcraft.ai.agent.api.tool;

import java.util.List;

import com.jstarcraft.ai.agent.api.AgentMemory;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolCommand;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolModule;
import com.jstarcraft.ai.agent.api.tool.annotation.ToolVariable;

/**
 * 假工具模块(四个工具命令覆盖扁平模式、嵌套模式与上下文注入;载荷和枚举样本是嵌套类型,放在类的末尾)
 *
 * @author Birdy
 *
 */
@ToolModule
public class MockToolModule {

    /** 最近一次 createItem 收到的载荷 */
    private Payload captured;

    /**
     * 回声工具(结果里带回注入的记忆文本)
     */
    @ToolCommand(description = "回声")
    public String echo(@ToolVariable(name = "message", description = "内容") String message, AgentMemory memory) {
        return "echo:" + message + ":" + memory.toPrompt();
    }

    /**
     * 扁平模式的工具(可选参数、必填参数与枚举入参并存;memory 只占一个上下文注入参数名)
     */
    @ToolCommand(name = "find_things", description = "查找物品")
    public String findThings(AgentMemory memory, @ToolVariable(name = "query", description = "名称关键词") String query, @ToolVariable(name = "spaceId", description = "空间标识", required = true) Long spaceId, @ToolVariable(name = "positionId", description = "位置标识") String positionId, @ToolVariable(name = "order", description = "排序方向") Order order) {
        return "query=" + query + ",spaceId=" + spaceId + ",positionId=" + positionId + ",order=" + order;
    }

    /**
     * 嵌套模式的工具(POJO 载荷),并留下载荷供用例检查
     */
    @ToolCommand(description = "创建物品")
    public String createItem(@ToolVariable(name = "item", description = "物品载荷") Payload item) {
        this.captured = item;
        return "created";
    }

    /**
     * 嵌套模式的工具(带泛型的集合载荷)
     */
    @ToolCommand(description = "按别名查找物品")
    public List<String> findItemByAliases(@ToolVariable(name = "aliases", description = "物品别名列表") List<String> aliases) {
        return aliases;
    }

    /**
     * 没有标注 @ToolCommand 的普通方法(扫描时应被忽略)
     */
    public void withoutCommand() {
    }

    /**
     * 获取最近一次 createItem 收到的载荷
     */
    public Payload getCaptured() {
        return captured;
    }

    /**
     * 假载荷(嵌套模式的 POJO)
     *
     * @author Birdy
     *
     */
    public static class Payload {

        @ToolVariable(name = "name", description = "物品名称")
        public String name;

        @ToolVariable(name = "stock", description = "库存数量")
        public Integer stock;

        @ToolVariable(name = "tags", description = "类型标签标识列表")
        public List<Long> tags;

        @ToolVariable(name = "aliases", description = "物品别名列表")
        public List<String> aliases;

    }

    /**
     * 假枚举(扁平模式的枚举入参)
     *
     * @author Birdy
     *
     */
    public enum Order {

        /** 升序 */
        ASC,

        /** 降序 */
        DESC

    }

}
