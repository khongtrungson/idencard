#!/usr/bin/env bash
# ==============================================================================
# IdenCard SmartCard + Desktop App Launcher
# Tự động khởi chạy Java Card Simulator, nạp Applet và mở Desktop Terminal App
# ==============================================================================

set -e

RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
CYAN='\033[0;36m'
NC='\033[0m'

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
SMARTCARD_DIR="$SCRIPT_DIR/smartcard"
DESKTOP_DIR="$SCRIPT_DIR/desktop-app"
PORT_SIMULATOR=9025

export JAVA_HOME="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
export JC_HOME_TOOLS="${JC_HOME_TOOLS:-/home/trungson/JavaCard/tools}"
export JC_HOME_SIMULATOR="${JC_HOME_SIMULATOR:-/home/trungson/JavaCard/simulator}"

SKIP_BUILD_CARD=0
KEEP_SIM=0
STARTED_SIM_BY_US=0
SIM_PID=""

usage() {
    echo -e "${CYAN}Cách dùng:${NC} $0 [tùy chọn]"
    echo "  --no-build-card   Bỏ qua bước biên dịch lại SmartCard Applet (nếu đã có .cap)"
    echo "  --keep-sim        Giữ Java Card Simulator chạy nền sau khi đóng Desktop App"
    echo "  -h, --help        Hiển thị hướng dẫn này"
}

while [[ $# -gt 0 ]]; do
    case "$1" in
        --no-build-card)
            SKIP_BUILD_CARD=1
            shift
            ;;
        --keep-sim)
            KEEP_SIM=1
            shift
            ;;
        -h|--help)
            usage
            exit 0
            ;;
        *)
            echo -e "${RED}[ERROR] Tham số không hợp lệ: $1${NC}"
            usage
            exit 1
            ;;
    esac
done

cleanup() {
    if [[ "$STARTED_SIM_BY_US" -eq 1 && "$KEEP_SIM" -eq 0 && -n "$SIM_PID" ]]; then
        if kill -0 "$SIM_PID" 2>/dev/null; then
            echo -e "\n${YELLOW}==> Đang dừng Java Card Simulator (PID: $SIM_PID)...${NC}"
            kill "$SIM_PID" 2>/dev/null || true
        fi
    fi
}
trap cleanup EXIT INT TERM

check_prerequisites() {
    if [[ ! -x "$JAVA_HOME/bin/java" || ! -x "$JAVA_HOME/bin/javac" ]]; then
        echo -e "${RED}[ERROR] Không tìm thấy JDK tại JAVA_HOME=$JAVA_HOME${NC}"
        exit 1
    fi
    if ! command -v mvn &>/dev/null; then
        echo -e "${RED}[ERROR] Không tìm thấy 'mvn'. Vui lòng cài đặt Apache Maven.${NC}"
        exit 1
    fi
    if [[ ! -d "$JC_HOME_TOOLS" ]]; then
        echo -e "${RED}[ERROR] Không tìm thấy JC_HOME_TOOLS tại: $JC_HOME_TOOLS${NC}"
        exit 1
    fi
    if [[ ! -x "$JC_HOME_SIMULATOR/runtime/bin/jcsl" ]]; then
        echo -e "${RED}[ERROR] Không tìm thấy jcsl tại: $JC_HOME_SIMULATOR/runtime/bin/jcsl${NC}"
        exit 1
    fi
}

is_port_open() {
    (echo >/dev/tcp/127.0.0.1/"$PORT_SIMULATOR") >/dev/null 2>&1
}

start_simulator() {
    echo -e "${BLUE}==> [1/4] Kiểm tra Java Card Simulator (cổng $PORT_SIMULATOR)...${NC}"
    if is_port_open; then
        echo -e "${GREEN}    Simulator đã đang chạy trên cổng $PORT_SIMULATOR.${NC}"
        return 0
    fi

    echo -e "${YELLOW}    Simulator chưa chạy. Đang khởi chạy jcsl ngầm...${NC}"
    mkdir -p /tmp/idencard
    "$JC_HOME_SIMULATOR/runtime/bin/jcsl" > /tmp/idencard/simulator.log 2>&1 &
    SIM_PID=$!
    STARTED_SIM_BY_US=1
    echo -e "    PID Simulator: $SIM_PID (Log: /tmp/idencard/simulator.log)"

    local count=0
    while ! is_port_open; do
        sleep 0.5
        count=$((count + 1))
        if [[ $count -gt 20 ]]; then
            echo -e "${RED}[ERROR] Simulator không mở cổng $PORT_SIMULATOR sau 10 giây!${NC}"
            cat /tmp/idencard/simulator.log || true
            exit 1
        fi
    done
    echo -e "${GREEN}    Simulator đã sẵn sàng trên cổng $PORT_SIMULATOR!${NC}"
}

build_smartcard() {
    local cap_file="$SMARTCARD_DIR/deliverables/com/idencard/applet/javacard/applet.cap"
    if [[ "$SKIP_BUILD_CARD" -eq 1 && -f "$cap_file" ]]; then
        echo -e "${YELLOW}==> [2/4] Bỏ qua biên dịch Applet (dùng file .cap hiện có).${NC}"
        return 0
    fi

    echo -e "${BLUE}==> [2/4] Biên dịch & đóng gói SmartCard Applet (.cap)...${NC}"
    mkdir -p "$SMARTCARD_DIR/bin"
    "$JAVA_HOME/bin/javac" -d "$SMARTCARD_DIR/bin" -g --release 10 -proc:none \
        -cp ".:$JC_HOME_TOOLS/lib/api_classic-3.2.0.jar:$JC_HOME_TOOLS/lib/tools.jar:$JC_HOME_TOOLS/lib/api_classic_annotations-3.2.0.jar" \
        $(find "$SMARTCARD_DIR/src/main/java" -name "*.java")

    (
        cd "$SMARTCARD_DIR/src"
        shopt -s nullglob
        for conf in ../configurations/*.conf; do
            "$JC_HOME_TOOLS/bin/converter.sh" -config "$conf"
        done
        for exp in $(find ../deliverables -name "*.exp"); do
            "$JC_HOME_TOOLS/bin/verifyexp.sh" "$exp"
        done
    )
    echo -e "${GREEN}    Biên dịch Applet thành công!${NC}"
}

deploy_smartcard() {
    echo -e "${BLUE}==> [3/4] Nạp Applet lên Simulator (localhost:$PORT_SIMULATOR)...${NC}"
    mkdir -p "$SMARTCARD_DIR/tools/bin"
    "$JAVA_HOME/bin/javac" -d "$SMARTCARD_DIR/tools/bin" \
        -cp "$JC_HOME_SIMULATOR/client/AMService/amservice.jar:$JC_HOME_SIMULATOR/client/COMService/socketprovider.jar" \
        "$SMARTCARD_DIR/tools/src/com/idencard/tools/DeployClient.java"

    local cap_file="$SMARTCARD_DIR/deliverables/com/idencard/applet/javacard/applet.cap"
    local config_file="$SMARTCARD_DIR/client.config.properties"

    "$JAVA_HOME/bin/java" \
        -p "$JC_HOME_SIMULATOR/client/AMService/amservice.jar:$JC_HOME_SIMULATOR/client/COMService/socketprovider.jar" \
        --module-path "$JC_HOME_SIMULATOR/client/AMService:$JC_HOME_SIMULATOR/client/COMService" \
        --add-modules ALL-MODULE-PATH \
        -cp "$SMARTCARD_DIR/tools/bin" \
        com.idencard.tools.DeployClient "$cap_file" "$config_file"
    echo -e "${GREEN}    Nạp Applet thành công!${NC}"
}

run_desktop_app() {
    echo -e "${BLUE}==> [4/4] Chuẩn bị và khởi chạy IdenCard Desktop App...${NC}"
    (
        cd "$SCRIPT_DIR"
        mvn -N install -DskipTests -q
        mvn -f "$SCRIPT_DIR/shared/pom.xml" install -DskipTests -q
    )
    echo -e "${CYAN}======================================================${NC}"
    echo -e "${GREEN}  SmartCard Simulator : localhost:$PORT_SIMULATOR (AID: F00000000101020304)${NC}"
    echo -e "${GREEN}  Đang mở JavaFX Desktop Terminal...${NC}"
    echo -e "${CYAN}======================================================${NC}"
    cd "$DESKTOP_DIR"
    mvn javafx:run
}

echo -e "${CYAN}======================================================${NC}"
echo -e "${CYAN}    IdenCard - SmartCard & Desktop App Launcher       ${NC}"
echo -e "${CYAN}======================================================${NC}"

check_prerequisites
start_simulator
build_smartcard
deploy_smartcard
run_desktop_app
