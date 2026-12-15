#include <QGuiApplication>
#include <QQmlApplicationEngine>
#include <QQmlContext>
#include <QIcon>
#include "SecurityBridge.hpp"

int main(int argc, char *argv[]) {
    QGuiApplication app(argc, argv);
    app.setApplicationName("Telefam");
    app.setOrganizationDomain("com.telefam.developersforrum.app");
    app.setWindowIcon(QIcon(":/Telefam/Desktop/resources/telefam_icon.svg"));

    SecurityBridge bridge;
    QQmlApplicationEngine engine;
    engine.rootContext()->setContextProperty("securityBridge", &bridge);

    const QUrl url(QStringLiteral("qrc:/Telefam/Desktop/qml/TelefamDesktopApp.qml"));
    QObject::connect(&engine, &QQmlApplicationEngine::objectCreated, &app, [url](QObject *obj, const QUrl &objUrl) {
        if (!obj && url == objUrl) QCoreApplication::exit(-1);
    }, Qt::QueuedConnection);
    engine.load(url);

    return app.exec();
}
