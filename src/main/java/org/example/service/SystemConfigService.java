package org.example.service;

import lombok.RequiredArgsConstructor;
import org.example.entity.SystemConfig;
import org.example.repository.SystemConfigRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class SystemConfigService {

    private final SystemConfigRepository repository;

    @Transactional
    public void ensureDefaults() {
        putIfAbsent("system.name", "在线考试系统", "系统名称，显示在页面标题中", "基础设置");
        putIfAbsent("notice.content", "欢迎使用在线考试系统，请诚信应考！", "学生端展示的通知公告内容", "基础设置");
        putIfAbsent("login.max.fail.count", "5", "连续登录失败达到该次数后锁定账号", "安全设置");
        putIfAbsent("login.lock.minutes", "10", "账号锁定时长（分钟）", "安全设置");
        putIfAbsent("exam.default.duration.minutes", "120", "考试默认时长建议值（分钟）", "考试设置");
        putIfAbsent("student.see.unpublished.score", "false", "学生是否可查看未发布的成绩（true/false）", "成绩设置");
        putIfAbsent("backup.retention.days", "30", "建议备份文件保留天数", "备份设置");

        // 新增：大模型学情分析配置
        putIfAbsent("llm.enabled", "false", "是否启用大模型分析（true/false）；配置 api-key 后自动生效", "AI设置");
        putIfAbsent("llm.base-url", "https://api.deepseek.com/v1", "OpenAI兼容接口地址，如 https://api.deepseek.com/v1 或 https://api.openai.com/v1", "AI设置");
        putIfAbsent("llm.api-key", "", "大模型 API Key（留空则使用内置规则分析兜底）", "AI设置");
        putIfAbsent("llm.model", "deepseek-chat", "大模型名称，如 deepseek-chat、gpt-4o-mini 等", "AI设置");
    }

    private void putIfAbsent(String key, String value, String desc, String group) {
        if (repository.findByConfigKey(key).isPresent()) return;
        SystemConfig c = new SystemConfig();
        c.setConfigKey(key);
        c.setConfigValue(value);
        c.setDescription(desc);
        c.setGroupName(group);
        c.setUpdatedTime(LocalDateTime.now());
        c.setUpdatedBy("system");
        repository.save(c);
    }

    public List<SystemConfig> getAll() {
        return repository.findAll().stream()
                .sorted(Comparator.comparing(SystemConfig::getGroupName,
                                Comparator.nullsLast(String::compareTo))
                        .thenComparing(SystemConfig::getId))
                .toList();
    }

    public String getString(String key, String defaultVal) {
        return repository.findByConfigKey(key)
                .map(SystemConfig::getConfigValue)
                .filter(v -> v != null && !v.trim().isEmpty())
                .orElse(defaultVal);
    }

    public int getInt(String key, int defaultVal) {
        try {
            return Integer.parseInt(getString(key, String.valueOf(defaultVal)).trim());
        } catch (Exception e) {
            return defaultVal;
        }
    }

    public boolean getBoolean(String key, boolean defaultVal) {
        String v = getString(key, String.valueOf(defaultVal)).trim();
        return "true".equalsIgnoreCase(v) || "1".equals(v) || "yes".equalsIgnoreCase(v);
    }

    @Transactional
    public void batchUpdate(Map<String, String> values, String operator) {
        if (values == null || values.isEmpty()) return;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            SystemConfig c = repository.findByConfigKey(entry.getKey()).orElseGet(() -> {
                SystemConfig nc = new SystemConfig();
                nc.setConfigKey(entry.getKey());
                nc.setGroupName("自定义设置");
                nc.setDescription("");
                return nc;
            });
            c.setConfigValue(entry.getValue());
            c.setUpdatedTime(LocalDateTime.now());
            c.setUpdatedBy(operator);
            repository.save(c);
        }
    }
}