package com.idencard.desktop;

import atlantafx.base.theme.PrimerLight;
import com.idencard.desktop.ui.MainView;
import com.idencard.desktop.ui.TerminalContext;
import javafx.application.Application;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * IdenCard Desktop Terminal - Ứng dụng máy tính giao tiếp thẻ ảo JCIDE.
 * 4 nghiệp vụ chính: Mua hàng, Chấm công, Ra vào, Quản lý thẻ.
 */
public class DesktopApp extends Application {
    private static final Logger log = LoggerFactory.getLogger(DesktopApp.class);

    private TerminalContext terminalContext;
    private MainView mainView;

    @Override
    public void start(Stage primaryStage) {
        try {
            log.info("Starting IdenCard Desktop Terminal...");
            Application.setUserAgentStylesheet(new PrimerLight().getUserAgentStylesheet());

            this.terminalContext = new TerminalContext();
            this.mainView = new MainView(terminalContext);

            Scene scene = new Scene(mainView, 1180, 760);
            var cssUrl = DesktopApp.class.getResource("/css/terminal-style.css");
            if (cssUrl != null) {
                scene.getStylesheets().add(cssUrl.toExternalForm());
            }

            primaryStage.setTitle("IdenCard Desktop Terminal");
            primaryStage.setMinWidth(1080);
            primaryStage.setMinHeight(700);
            primaryStage.setScene(scene);
            primaryStage.show();
        } catch (Exception e) {
            log.error("Failed to start Desktop Terminal", e);
            throw new RuntimeException(e);
        }
    }

    @Override
    public void stop() {
        log.info("Stopping Desktop Terminal...");
        if (mainView != null) {
            mainView.shutdown();
        }
        if (terminalContext != null) {
            terminalContext.close();
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
