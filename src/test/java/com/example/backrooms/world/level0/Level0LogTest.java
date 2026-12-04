package com.example.backrooms.world.level0;

import com.example.backrooms.config.BackroomsConfig;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.layout.PatternLayout;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;

import static com.example.backrooms.world.level0.Level0RegenHelpersTest.check;

/** Tests explicit debugLogging at INFO and DEBUG logger thresholds. */
public final class Level0LogTest {
    public static void main(String[] args) throws Exception {
        Field flag = BackroomsConfig.class.getDeclaredField("debugLogging");
        flag.setAccessible(true);
        boolean oldFlag = flag.getBoolean(null);
        var logger = (org.apache.logging.log4j.core.Logger) Level0Log.LOG;
        Level oldLevel = logger.getLevel();
        List<String> events = new ArrayList<>();
        AbstractAppender recorder = new AbstractAppender("regen-log-test", null,
                PatternLayout.createDefaultLayout(), false, org.apache.logging.log4j.core.config.Property.EMPTY_ARRAY) {
            @Override
            public void append(LogEvent event) {
                events.add(event.getMessage().getFormattedMessage());
            }
        };
        recorder.start();
        logger.addAppender(recorder);
        try {
            logger.setLevel(Level.DEBUG);
            flag.setBoolean(null, false);
            Level0Log.debug("hidden={}", 1);
            check(events.isEmpty(), "debugLogging=false ignored");
            logger.setLevel(Level.INFO);
            flag.setBoolean(null, true);
            Level0Log.debug("visible={}", 42);
            check(events.equals(List.of("visible=42")), "explicit diagnostics hidden at INFO / bad format");
        } finally {
            flag.setBoolean(null, oldFlag);
            logger.removeAppender(recorder);
            logger.setLevel(oldLevel);
            recorder.stop();
        }
        System.out.println("Level0LogTest: PASS");
    }
}
