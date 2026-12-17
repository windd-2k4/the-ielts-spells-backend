package com.theieltsspells.aimentor.application.conversation;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.datasource.AbstractDataSource;
import javax.sql.DataSource;
import java.lang.management.ManagementFactory;
import java.lang.reflect.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.atomic.*;

/** Test-only JDBC execution counters. No production dependency, cache or authorization shortcut. */
@TestConfiguration(proxyBeanMethods=false)
class Phase7JdbcMetrics {
    static final AtomicLong executions = new AtomicLong();
    static final AtomicInteger borrowed = new AtomicInteger();
    static volatile HikariDataSource pool;
    @Bean static BeanPostProcessor measuredDataSource() {
        return new BeanPostProcessor() {
            @Override public Object postProcessAfterInitialization(Object bean,String name) {
                if (!name.equals("dataSource") || !(bean instanceof DataSource source)) return bean;
                if (source instanceof HikariDataSource hikari) pool=hikari;
                return new MeasuredSource(source);
            }
        };
    }
    static Map<String,Object> snapshot() {
        var memory=ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
        var result=new LinkedHashMap<String,Object>();
        result.put("jdbcExecuteCalls",executions.get());result.put("borrowedConnections",borrowed.get());
        result.put("heapUsedBytes",memory.getUsed());result.put("heapMaxBytes",memory.getMax());
        result.put("cpuNanos",ProcessHandle.current().info().totalCpuDuration().map(java.time.Duration::toNanos).orElse(-1L));
        result.put("logicalProcessors",Runtime.getRuntime().availableProcessors());
        if(pool!=null&&pool.getHikariPoolMXBean()!=null) {
            var mx=pool.getHikariPoolMXBean();result.put("poolActive",mx.getActiveConnections());
            result.put("poolIdle",mx.getIdleConnections());result.put("poolTotal",mx.getTotalConnections());
            result.put("poolAwaiting",mx.getThreadsAwaitingConnection());
        }
        return result;
    }
    static final class MeasuredSource extends AbstractDataSource implements AutoCloseable {
        private final DataSource delegate;
        MeasuredSource(DataSource delegate) {this.delegate=delegate;}
        @Override public Connection getConnection() throws SQLException {return measured(delegate.getConnection());}
        @Override public Connection getConnection(String user,String password) throws SQLException {return measured(delegate.getConnection(user,password));}
        @Override public <T>T unwrap(Class<T> type) throws SQLException {return delegate.unwrap(type);}
        @Override public boolean isWrapperFor(Class<?> type) throws SQLException {return delegate.isWrapperFor(type);}
        @Override public void close() throws Exception {if(delegate instanceof AutoCloseable closeable)closeable.close();}
    }
    static Connection measured(Connection real) {
        borrowed.incrementAndGet();var closed=new AtomicBoolean();
        return (Connection)Proxy.newProxyInstance(Connection.class.getClassLoader(),new Class<?>[]{Connection.class},(proxy,method,args)->{
            try {
                if(method.getName().equals("close")) {
                    try {return method.invoke(real,args);} finally {if(closed.compareAndSet(false,true))borrowed.decrementAndGet();}
                }
                Object result=method.invoke(real,args);
                if(result instanceof Statement statement) {
                    Class<?> type=result instanceof CallableStatement?CallableStatement.class:result instanceof PreparedStatement?PreparedStatement.class:Statement.class;
                    return Proxy.newProxyInstance(type.getClassLoader(),new Class<?>[]{type},(p,m,a)->{
                        try {if(m.getName().startsWith("execute"))executions.incrementAndGet();return m.invoke(statement,a);}
                        catch(InvocationTargetException e){throw e.getCause();}
                    });
                }
                return result;
            }catch(InvocationTargetException e){throw e.getCause();}
        });
    }
}
