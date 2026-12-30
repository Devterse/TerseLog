# 처음 배포하기 (terselog.com)

서버를 처음 만들어 보는 사람이 위에서부터 차례로 따라 하는 안내서입니다. 설정의 이유와 자세한 동작은 `docs/environment.md`에 있습니다.

## 완성된 모습

| 주소 | 무엇 | 어디서 도나 |
|---|---|---|
| `https://terselog.com` | 화면(TerseLog-Front) | Cloudflare Workers |
| `https://api.terselog.com` | 서버(이 저장소) | Oracle Cloud 서버 안의 Docker |
| `no-reply@terselog.com` | 가입 인증·비밀번호 재설정 메일 | Resend |

화면과 서버는 꼭 같은 `terselog.com` 도메인을 써야 합니다. 다르면 브라우저가 로그인 쿠키를 보내지 않아 새로고침할 때마다 로그인이 풀립니다.

## 전체 순서

| 단계 | 할 일 | 끝났다는 표시 |
|---|---|---|
| 1 | Resend에서 메일 준비 | 도메인이 Verified |
| 2 | Oracle 서버 만들기 | 공인 IP가 생김 |
| 3 | 80·443 포트 열기 | 규칙 3개가 보임 |
| 4 | 서버에 Docker 설치 | `docker run --rm hello-world` 성공 |
| 5 | `api.terselog.com`을 서버에 연결 | `dig` 결과가 서버 IP |
| 6 | `.env.prod` 채우기 | 빈 필수 칸이 없음 |
| 7 | 첫 실행 | 모두 `healthy` |
| 8 | 화면 배포 | `terselog.com`이 열림 |
| 9 | 직접 가입해 보기 | 메일이 오고 글이 써짐 |
| 10 | 백업 켜기 | 백업 폴더가 생김 |
| 11 | 모니터링 붙이기(선택) | 텔레그램에 테스트 메시지가 옴 |

버튼 이름은 2026년 12월에 각 서비스의 공식 문서에서 확인했습니다. 화면이 바뀌었으면 비슷한 이름을 찾으세요.

**비밀 값 지키기**: 비밀번호, API 키, `.env.prod` 내용, SSH 개인 키는 채팅·GitHub·화면 캡처에 올리지 마세요. 비밀번호 관리 앱에 보관하세요.

---

## 1. 메일 준비(Resend)

메일 도메인 확인에 시간이 걸릴 수 있어 가장 먼저 합니다. 메일 설정이 없으면 서버가 아예 켜지지 않습니다.

1. Resend에 가입하고 **Domains**에서 `terselog.com`을 추가합니다.
2. **Sign in to Cloudflare**를 누르면 필요한 DNS 기록이 자동으로 들어갑니다.
3. 상태가 **Verified**가 될 때까지 기다립니다. 보통 몇 분이고 길면 72시간입니다.
4. **API Keys**에서 키를 만듭니다. 권한은 **Sending access**, 도메인은 `terselog.com`을 고릅니다. `re_`로 시작하는 키는 한 번만 보이니 바로 비밀번호 관리 앱에 저장하세요.

무료 요금제는 하루 100통, 한 달 3,000통입니다. 하루에 100명 넘게 가입하면 그날은 인증 메일이 더 나가지 않습니다. 한 사람이 이 한도를 다 쓰지 못하게, 같은 인터넷 주소(IP)에서는 하루에 가입 10번, 그 밖의 메일 요청 20번까지만 받습니다.

## 2. 서버 만들기(Oracle Cloud)

**가입할 때 주의**: 홈 리전(Home Region)은 나중에 바꿀 수 없고, 무료 서버는 홈 리전에만 만들 수 있습니다. **Japan Central (Osaka)** 를 고르세요.

- **왜 오사카인가**: 2026년 12월에 새로 가입할 때 고를 수 있는 목록에 한국(서울·춘천)이 없었습니다. 오사카는 한국에서 가깝고, [Oracle 문서](https://docs.oracle.com/en-us/iaas/Content/FreeTier/freetier_topic-Always_Free_Resources.htm)에서 무료 Ampere 서버를 못 만든다고 적힌 곳은 춘천뿐입니다.
- **회원 정보가 일본에 저장됩니다.** 그래서 프론트 저장소의 개인정보 처리방침(`src/legal/privacy.md` 5·6절)에 Oracle과 일본 오사카를 적어 두었습니다. 다른 나라나 업체로 옮기면 그 문서도 같이 고치세요.

1. 로그인한 화면 오른쪽 위의 지역이 **Japan Central (Osaka)** 인지 보고, 메뉴 → **Compute** → **Instances** → **Create instance**
2. 아래처럼 고릅니다.

   | 항목 | 고를 것 |
   |---|---|
   | Name | `terselog` |
   | Image | **Change image** → Ubuntu → **Canonical Ubuntu 24.04** (Minimal 아님) |
   | Shape | **Change shape** → Virtual machine → Ampere → **VM.Standard.A1.Flex** |
   | OCPU / 메모리 | **2 OCPU / 6 GB** |
   | Primary network | Create new virtual cloud network |
   | Subnet | Create new public subnet |
   | Public IPv4 address | Assign a public IPv4 address |
   | SSH keys | **Generate a key pair for me** → **Save private key** |
   | Boot volume | 그대로(약 50 GB) |

3. **Create**를 누르고 **Running**이 되면 **Public IP address**를 적어 둡니다. 아래에서는 `<서버IP>`라고 씁니다.

개인 키 파일은 이때만 받을 수 있고, 잃어버리면 서버에 들어갈 수 없습니다.

- **크기를 이렇게 고른 이유**: 무료 한도는 합쳐서 2 OCPU·12 GB, 디스크는 200 GB입니다(2026년 12월 Oracle 문서 기준. 서버 크기는 2026년에 절반으로 줄었습니다). 가입 후 30일 체험 기간에는 더 크게도 만들 수 있지만, 한도를 넘긴 채 체험이 끝나면 Ampere 서버가 모두 멈추고 30일 뒤 지워집니다. 이 서비스의 메모리 제한은 합쳐서 약 1.8 GB라 6 GB면 넉넉합니다.
- **"Out of host capacity"가 나오면** 그 리전의 무료 서버가 잠시 동난 것입니다. 시간을 두고 다시 시도하세요. 며칠 걸릴 수도 있으니 일찍 만들어 두는 편이 좋습니다. 오사카에는 서버 구역(Availability Domain)이 하나뿐이라 다른 구역으로 바꿔 볼 수는 없습니다. 계속 안 되면 유료 계정(Pay as You Go)으로 바꾸는 방법도 있습니다. 무료 한도 안에서는 돈이 나가지 않지만, 한도를 넘기면 요금이 나옵니다.
- **무료 서버는 회수될 수 있습니다.** 7일 동안 CPU·네트워크·메모리 사용률이 모두 20% 미만이면 Oracle이 "놀고 있는 서버"로 보고 회수할 수 있습니다. 방문자가 적은 블로그는 여기에 해당할 수 있습니다. 메모리를 12 GB로 크게 잡지 않는 이유이기도 하지만, 6 GB여도 안전하다는 보장은 없습니다. 그래서 **10단계의 백업을 내 컴퓨터에도 받아 두는 것**이 중요합니다.

### 서버에 들어가기

Mac 터미널에서 실행합니다. 첫 줄의 파일 이름은 내려받은 키 이름으로 바꾸세요.

```bash
mkdir -p ~/.ssh && mv ~/Downloads/ssh-key-*.key ~/.ssh/terselog.key
chmod 600 ~/.ssh/terselog.key
ssh -i ~/.ssh/terselog.key ubuntu@<서버IP>
```

처음에는 `yes`를 입력합니다. 앞부분이 `ubuntu@terselog`로 바뀌면 서버 안입니다. 이제부터 **[서버]** 라고 적힌 명령은 여기서, **[Mac]** 은 내 컴퓨터에서 실행합니다.

## 3. 포트 열기

Oracle은 처음에 SSH(22)만 열어 둡니다. 웹에 필요한 포트를 엽니다.

1. 메뉴 → **Networking** → **Virtual Cloud Networks** → 방금 만든 네트워크 → public subnet → **Default Security List**
2. **Add Ingress Rules**로 아래 세 개를 넣습니다. **Stateless는 체크하지 않고**, Source port range는 비워 둡니다.

   | Source CIDR | IP Protocol | Destination Port Range | 쓰는 곳 |
   |---|---|---|---|
   | `0.0.0.0/0` | TCP | `80` | 인증서 발급, https로 넘겨 주기 |
   | `0.0.0.0/0` | TCP | `443` | https |
   | `0.0.0.0/0` | UDP | `443` | 더 빠른 https(HTTP/3) |

3306(DB), 6379(Redis), 8080, 8081은 **절대 열지 마세요.**

**서버 안의 방화벽(iptables)은 건드리지 않아도 됩니다.** Oracle의 Ubuntu는 서버 안에서도 포트를 막지만, Docker가 연 포트는 그 규칙보다 먼저 처리됩니다. 인터넷의 다른 글처럼 `iptables-restore`나 `netfilter-persistent reload`를 실행하면 오히려 Docker의 규칙이 지워집니다. 이미 실행했다면 `sudo systemctl restart docker`로 되살립니다.

## 4. Docker 설치

**[서버]** 에서 [Docker 공식 방법](https://docs.docker.com/engine/install/ubuntu/)대로 설치합니다. 한 덩어리씩 붙여 넣으세요.

```bash
sudo apt update && sudo apt -y upgrade
sudo apt -y install ca-certificates curl git
sudo install -m 0755 -d /etc/apt/keyrings
sudo curl -fsSL https://download.docker.com/linux/ubuntu/gpg -o /etc/apt/keyrings/docker.asc
sudo chmod a+r /etc/apt/keyrings/docker.asc
```

```bash
sudo tee /etc/apt/sources.list.d/docker.sources > /dev/null <<EOF
Types: deb
URIs: https://download.docker.com/linux/ubuntu
Suites: $(. /etc/os-release && echo "$VERSION_CODENAME")
Components: stable
Architectures: $(dpkg --print-architecture)
Signed-By: /etc/apt/keyrings/docker.asc
EOF
```

```bash
sudo apt update
sudo apt -y install docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
sudo usermod -aG docker ubuntu
sudo reboot
```

1분쯤 뒤 다시 들어가서 확인합니다.

```bash
docker run --rm hello-world
```

`Hello from Docker!`가 나오면 됩니다. docker 그룹은 관리자 권한과 같으니 `ubuntu` 말고 다른 사용자는 넣지 마세요.

## 5. 주소 연결(DNS)

Cloudflare → `terselog.com` → **DNS** → **Records** → **Add record**

| Type | Name | IPv4 address | Proxy status |
|---|---|---|---|
| A | `api` | `<서버IP>` | **DNS only**(회색 구름) |

**주황 구름(Proxied)으로 두면 안 됩니다.** 모든 방문자가 Cloudflare의 IP로 보여서, 한 사람이 비밀번호를 여러 번 틀리면 다른 사람까지 잠길 수 있습니다(`docs/environment.md` "프록시와 실제 IP").

화면 주소 `terselog.com`(Name이 `@`)의 A·CNAME 기록은 손으로 만들거나 지우지 마세요. 8단계에서 자동으로 생깁니다. Resend가 넣은 메일용 기록도 그대로 둡니다.

**[Mac]** 에서 확인합니다. 서버 IP가 나오면 다음으로 갑니다.

```bash
dig +short api.terselog.com
```

확인되기 전에 7단계를 실행하면 https 인증서 발급이 실패하고, 여러 번 반복하면 한동안 발급이 막힐 수 있습니다.

## 6. 설정 파일(.env.prod) 채우기

**[서버]** 에서 배포 파일을 받습니다. `deploy` 폴더(와 저장소 맨 위의 파일 몇 개)만 내려옵니다.

```bash
git clone --depth 1 --filter=blob:none --sparse https://github.com/Devterse/TerseLog.git ~/TerseLog
cd ~/TerseLog && git sparse-checkout set deploy && cd deploy
cp .env.prod.example .env.prod && chmod 600 .env.prod
```

서버 내부용 비밀번호 4개는 직접 지을 필요가 없습니다. 아래를 붙여 넣으면 빈 칸에 무작위 값이 들어갑니다(이미 채운 칸은 바꾸지 않습니다).

```bash
for k in MARIADB_PASSWORD MARIADB_ROOT_PASSWORD REDIS_PASSWORD; do sed -i "s|^$k=$|$k=$(openssl rand -hex 32)|" .env.prod; done
sed -i "s|^JWT_SECRET=$|JWT_SECRET=$(openssl rand -base64 48)|" .env.prod
```

나머지는 `nano .env.prod`로 직접 채웁니다. 저장은 `Ctrl+O` → `Enter`, 나가기는 `Ctrl+X`입니다.

| 이름 | 넣을 값 |
|---|---|
| `TERSELOG_TAG` | 배포할 버전. [Actions](https://github.com/Devterse/TerseLog/actions/workflows/ci.yml?query=branch%3Amain)에서 성공한 가장 위의 main 실행을 열면 아래쪽 요약에 `TERSELOG_TAG=sha-…`가 있습니다. `sha-`부터 넣습니다 |
| `SPRING_MAIL_PASSWORD` | 1단계의 Resend 키(`re_…`) |
| `ADMIN_EMAIL` | 관리자 이메일. 로그인할 때 씁니다 |
| `ADMIN_NICKNAME` | 화면에 보일 이름. 한글·영문·숫자 2~20자 |
| `ADMIN_PASSWORD` | 관리자 비밀번호. 8~64자, `$`·따옴표·공백은 쓰지 않기 |

주소(`terselog.com`)와 메모리 제한은 이미 맞게 들어 있으니 그대로 두세요. 앱 메모리 1g는 부하 측정으로 정한 값입니다(`docs/environment.md` "컨테이너 이미지").

다 채웠으면 `.env.prod` 내용을 비밀번호 관리 앱에도 저장하세요. `MARIADB_*` 값은 처음 실행할 때 DB에 새겨지므로, 실행한 뒤에는 파일만 바꾸면 접속이 안 됩니다.

## 7. 첫 실행

명령이 길어서 `dc`라는 짧은 이름을 만들어 둡니다. **[서버]** 에서 한 번만 하면 됩니다.

```bash
echo "alias dc='docker compose --env-file .env.prod -f compose.prod.yml'" >> ~/.bashrc && source ~/.bashrc
```

`dc`는 항상 `~/TerseLog/deploy` 폴더에서 씁니다.

```bash
cd ~/TerseLog/deploy
dc up -d --wait
dc ps
```

`app`, `mariadb`, `redis`에 `healthy`가 보이면 됩니다(`caddy`는 `Up`만 나옵니다). 이제 **[Mac]** 에서 확인합니다.

```bash
curl -i https://api.terselog.com/api/v1/boards
```

첫 줄이 `HTTP/2 200`이면 서버와 https가 모두 된 것입니다. 안 되면 맨 아래 "문제가 생기면"을 보세요.

### 관리자 비밀번호 지우기

관리자는 첫 실행 때 만들어졌습니다. `nano .env.prod`로 `ADMIN_` 세 줄의 `=` 뒤를 지우고 다시 실행합니다. 계정은 그대로 남습니다.

```bash
dc up -d --wait
```

## 8. 화면 배포(Cloudflare Workers)

프론트 저장소의 [배포 안내](https://github.com/Devterse/TerseLog-Front/blob/main/docs/deploy.md)를 따라 하고 돌아오세요.

## 9. 직접 써 보기

`https://terselog.com`에서 순서대로 해 봅니다.

- [ ] 프론트 저장소의 `src/legal/operator.ts`를 채웠다(`/privacy`와 `/terms`에 "초안" 안내가 없다)
- [ ] 관리자 이메일로 로그인하고 게시판을 하나 만든다
- [ ] 다른 이메일로 가입하고, 온 메일의 링크를 눌러 인증한다(스팸함도 확인)
- [ ] 새 계정으로 로그인하고 새로고침해도 로그인이 유지된다
- [ ] 이미지를 넣은 글을 쓰고 댓글을 단다
- [ ] 비밀번호 재설정 메일이 온다
- [ ] 휴대폰(와이파이 끄고)에서도 열린다
- [ ] 서버를 `sudo reboot`한 뒤 몇 분 안에 저절로 다시 열린다
- [ ] 서버가 방문자의 실제 IP를 본다: `docs/environment.md` "프록시와 실제 IP"의 "실제 IP 확인"

마지막 항목은 로그인 잠금이 엉뚱한 사람에게 걸리지 않는지 보는 것이라, 사람들에게 알리기 전에 꼭 확인하세요.

## 10. 백업

글·회원(DB)과 업로드 이미지를 매일 묶어 둡니다. 서비스는 멈추지 않습니다. 먼저 **[서버]** 에서 한 번 직접 해 봅니다.

```bash
cd ~/TerseLog/deploy && ./backup.sh
```

`백업 완료: …`가 나오면 매일 새벽 3시(한국 시간)에 저절로 돌게 합니다.

```bash
(crontab -l 2>/dev/null; echo '0 18 * * * $HOME/TerseLog/deploy/backup.sh >> $HOME/terselog-backup.log 2>&1') | crontab -
crontab -l
```

서버 시계는 UTC라서 18시가 한국의 새벽 3시입니다. 최근 7일 치를 `~/terselog-backups`에 남깁니다.

**서버 안의 백업만으로는 부족합니다.** 서버가 회수되거나 고장 나면 같이 사라집니다. 일주일에 한 번은 **[Mac]** 으로 받아 두세요.

```bash
rsync -av -e "ssh -i ~/.ssh/terselog.key" ubuntu@<서버IP>:terselog-backups/ ~/terselog-backups/ \
  && find ~/terselog-backups -mindepth 1 -maxdepth 1 -type d -name '20*' -mtime +22 -exec rm -rf {} +
```

둘째 줄은 받기에 성공했을 때만 23일이 지난 백업을 지웁니다. 개인정보 처리방침에 "백업은 최대 30일 보관"이라고 적었기 때문에, 탈퇴한 회원의 이메일이 옛 백업에 계속 남지 않게 매주 실행해야 합니다. 지우기 전에 방금 받은 최근 날짜의 폴더가 있는지 `ls ~/terselog-backups`로 확인하세요.

백업에는 회원 이메일이 들어 있으니 공유 폴더에 두지 마세요. `.env.prod`는 백업에 들어가지 않습니다.

### 백업으로 되돌리기

지금 있는 글·회원·이미지를 지우고 백업 시점으로 바꿉니다. 그 뒤에 쓴 글은 사라집니다.

`sed` 줄은 로그인용 비밀값(`JWT_SECRET`)을 새로 만듭니다. 빼먹으면 되돌린 직후 최대 10분 동안, 백업 뒤에 가입했다가 사라진 회원의 로그인이 새로 가입한 다른 회원의 계정으로 연결될 수 있습니다. 비밀번호 관리 앱에 `.env.prod`를 보관해 두었다면 새 값으로 바꿔 두세요.

```bash
cd ~/TerseLog/deploy
ls ~/terselog-backups
sed -i "s|^JWT_SECRET=.*|JWT_SECRET=$(openssl rand -base64 48)|" .env.prod
./restore.sh ~/terselog-backups/<백업 폴더>
```

`restore`라고 입력해야 시작합니다. 되돌린 뒤에는 모두 다시 로그인해야 합니다.

**서버를 새로 만들었을 때**: 2~7단계를 다시 한 뒤, Mac에 있는 백업을 올리고 위 명령을 실행합니다. DNS의 `api` 기록도 새 IP로 바꿉니다. 모니터링을 쓰고 있었다면 11단계도 다시 합니다.

```bash
rsync -av -e "ssh -i ~/.ssh/terselog.key" ~/terselog-backups/<백업 폴더> ubuntu@<새 서버IP>:terselog-backups/
```

## 11. 모니터링 붙이기(TerseWatch)

서버가 고장 나면 텔레그램으로 알려 주는 [TerseWatch](https://github.com/Devterse/TerseWatch)를 같은 서버에 설치합니다. 하지 않아도 서비스는 돌아갑니다. 1~9단계가 끝난 뒤에 하세요.

**텔레그램 준비**: 텔레그램에서 `@BotFather`에게 `/newbot`을 보내 봇을 만들고 토큰을 비밀번호 관리 앱에 저장합니다. 대화방은 **나만 있는 곳**으로 하세요. DB가 막혔을 때 그 순간 실행 중이던 SQL이 알림에 담길 수 있고, 거기에 회원 이메일이 들어 있을 수 있습니다. 알림을 받을 대화방의 번호(chat ID)를 알아내는 방법은 [TerseWatch README의 "Telegram 봇 설정"](https://github.com/Devterse/TerseWatch#telegram-봇-설정)에 있습니다.

**1) 프로그램 놓기**: TerseWatch는 직접 빌드합니다. **[Mac]** 에서 실행합니다(Go 필요). 서버에서 `uname -m`이 `aarch64`면 `arm64`, `x86_64`면 `amd64`입니다.

```bash
git clone https://github.com/Devterse/TerseWatch.git ~/TerseWatch && cd ~/TerseWatch   # 이미 있으면 cd와 git pull만
GOOS=linux GOARCH=arm64 make build
ssh -i ~/.ssh/terselog.key ubuntu@<서버IP> mkdir -p tersewatch-files
scp -i ~/.ssh/terselog.key -r bin/tersewatch deploy config.example.yaml ubuntu@<서버IP>:tersewatch-files/
```

**2) 계정과 폴더 만들기**: **[서버]** 에서 실행합니다. 로그 폴더의 주인 `10001`은 앱이 쓰는 번호입니다.

```bash
cd ~/tersewatch-files
sudo useradd --system --home-dir /var/lib/tersewatch --shell /usr/sbin/nologin tersewatch
sudo install -m 0755 tersewatch /usr/local/bin/tersewatch
sudo install -d -m 0750 -o root -g tersewatch /etc/tersewatch
sudo install -d -m 0750 -o tersewatch -g tersewatch /var/lib/tersewatch
sudo install -d -m 2750 -o 10001 -g tersewatch /var/log/terselog
sudo test -e /etc/tersewatch/config.yaml || sudo install -m 0640 -o root -g tersewatch config.example.yaml /etc/tersewatch/config.yaml
sudo test -e /etc/tersewatch/tersewatch.env || sudo install -m 0600 deploy/tersewatch.env.example /etc/tersewatch/tersewatch.env
sudo install -m 0644 deploy/tersewatch.service /etc/systemd/system/
```

나중에 TerseWatch를 새 버전으로 바꿀 때는 1)과 2)를 다시 한 뒤 `sudo systemctl daemon-reload && sudo systemctl restart tersewatch`를 실행합니다. 이미 채워 둔 설정 파일은 그대로 남고, `useradd`가 이미 있다고 하는 것은 정상입니다.

**3) TerseLog 쪽 켜기**: Redis와 앱이 한 번 다시 시작하므로 1분쯤 느려질 수 있습니다. 로그 폴더는 반드시 2)에서 만든 뒤에 적으세요. 폴더 주인이 10001이 아니면 앱은 켜져도 로그 파일이 생기지 않습니다.

```bash
cd ~/TerseLog/deploy
sed -i -f - .env.prod <<EOF
s|^TERSEWATCH_REDIS_PASSWORD=$|TERSEWATCH_REDIS_PASSWORD=$(openssl rand -hex 32)|
s|^APP_LOG_DIR=$|APP_LOG_DIR=/var/log/terselog|
EOF
grep -cE '^(TERSEWATCH_REDIS_PASSWORD|APP_LOG_DIR)=.+' .env.prod   # 2가 나와야 합니다
dc up -d --wait
```

2가 아니면 `.env.prod`가 옛 견본으로 만든 것이라 두 줄이 없습니다. `.env.prod` 맨 아래에 `TERSEWATCH_REDIS_PASSWORD=`와 `APP_LOG_DIR=`를 한 줄씩 넣고 다시 실행하세요.

**4) DB에 읽기 전용 계정 만들기**: 비밀번호를 새로 만들어 계정과 TerseWatch 설정에 함께 넣습니다. 한 덩어리로 붙여 넣으세요. 중간에 실패하면 같은 덩어리를 다시 붙여 넣어도 됩니다.

```bash
cd ~/TerseLog/deploy
DBPW=$(openssl rand -hex 32)
REDISPW=$(grep '^TERSEWATCH_REDIS_PASSWORD=' .env.prod | cut -d= -f2)
SQL=$(cat ~/tersewatch-files/deploy/mysql-readonly.sql)
[ -n "$SQL" ] && echo "DROP USER IF EXISTS 'tersewatch'@'%';
${SQL//CHANGE_ME/$DBPW}" \
  | dc exec -T mariadb sh -c 'MYSQL_PWD="$MARIADB_ROOT_PASSWORD" exec mariadb -uroot' \
  && sudo sed -i -f - /etc/tersewatch/tersewatch.env <<EOF && echo "계정 준비 완료"
s|^MAIN_DB_DSN=.*|MAIN_DB_DSN=tersewatch:$DBPW@tcp(127.0.0.1:3306)/|
s|^CACHE_REDIS_USERNAME=.*|CACHE_REDIS_USERNAME=tersewatch|
s|^CACHE_REDIS_PASSWORD=.*|CACHE_REDIS_PASSWORD=$REDISPW|
EOF
unset DBPW REDISPW SQL
```

`계정 준비 완료`가 나오면 됩니다.

**5) 컨테이너를 읽기만 하는 통로 켜기**

```bash
docker compose -f ~/tersewatch-files/deploy/docker-socket-proxy.compose.yml up -d
```

**6) 텔레그램 값 넣기**: `sudo nano /etc/tersewatch/tersewatch.env`에서 `TERSEWATCH_TELEGRAM_TOKEN=` 뒤에 봇 토큰을, `sudo nano /etc/tersewatch/config.yaml`에서 `chat_ids`에 대화방 번호를 넣습니다.

**7) 점검하고 켜기**

```bash
sudo systemd-run --pipe --wait -p User=tersewatch -p EnvironmentFile=/etc/tersewatch/tersewatch.env \
  /usr/local/bin/tersewatch check -config /etc/tersewatch/config.yaml -send-test
```

마지막 줄이 `0 FAIL`이고 텔레그램에 테스트 메시지가 오면 켭니다. `FAIL`이 있으면 그 줄에 이유가 적혀 있습니다.

```bash
sudo systemctl daemon-reload && sudo systemctl enable --now tersewatch
```

켠 뒤 텔레그램에서 `/status`를 보내 답이 오는지 봅니다. TerseWatch는 서버 자체가 꺼지면 알릴 수 없으니, 서버가 꺼진 것까지 알고 싶으면 README의 하트비트(`HEALTHCHECK_URL`)도 켜세요.

---

## 구글·GitHub 로그인 켜기

하지 않아도 이메일 로그인은 됩니다. 키를 넣기 전에는 버튼이 보이지 않습니다. 하나만 켜도 됩니다. 각각 5~10분쯤 걸리고 무료입니다. 메뉴 이름은 2026년 12월 기준이라 조금 다를 수 있습니다.

### 구글 키 받기

1. [Google Auth Platform](https://console.cloud.google.com/auth/overview)을 열고 로그인합니다. 위쪽에서 새 프로젝트를 만듭니다(이름은 `TerseLog`).
2. **Get started**(시작하기)를 누르고 채웁니다.
   - App name: `TerseLog`, User support email: 내 이메일
   - Audience: **External**(외부)
   - Contact information: 내 이메일
3. 왼쪽 **Branding**에서 채웁니다. 로고는 올리지 마세요(올리면 구글 심사를 받아야 합니다).
   - Application home page: `https://terselog.com`
   - Privacy policy: `https://terselog.com/privacy`, Terms of service: `https://terselog.com/terms`
   - Authorized domains: `terselog.com`
4. 왼쪽 **Audience**에서 **Publish app**을 눌러 상태를 **In production**으로 바꿉니다.
5. 왼쪽 **Clients** → **Create client** → 종류는 **Web application**. **Authorized redirect URIs**에 아래 주소를 그대로 넣고 만듭니다.
   ```
   https://terselog.com/oauth/callback/google
   ```
6. 나온 **Client ID**와 **Client secret**을 비밀번호 관리 앱에 바로 저장합니다. secret은 창을 닫으면 다시 볼 수 없습니다.

### GitHub 키 받기

1. [새 OAuth 앱 만들기](https://github.com/settings/applications/new)를 엽니다(GitHub → Settings → Developer settings → OAuth Apps → New OAuth App).
2. 채우고 **Register application**을 누릅니다.
   - Application name: `TerseLog`
   - Homepage URL: `https://terselog.com`
   - Authorization callback URL: `https://terselog.com/oauth/callback/github`
3. **Client ID**를 저장하고, **Generate a new client secret**을 눌러 나온 값도 바로 저장합니다. 다시 볼 수 없습니다.

### 서버에 넣기

키는 채팅이나 저장소에 올리지 말고 **[서버]** 의 `.env.prod`에만 넣습니다.

```bash
cd ~/TerseLog/deploy
nano .env.prod          # 아래 이름의 = 뒤를 채운다
dc up -d --wait
```

| 이름 | 넣을 값 |
|---|---|
| `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` | 구글에서 받은 값 |
| `GITHUB_CLIENT_ID`, `GITHUB_CLIENT_SECRET` | GitHub에서 받은 값 |
| `APP_OAUTH_REDIRECT_BASE` | `https://terselog.com/oauth/callback`(견본에 들어 있음) |

`https://terselog.com/login`에 버튼이 보이면 각각 한 번씩 로그인해 봅니다. 관리자 이메일과 같은 구글 계정으로 로그인하면 관리자 계정에 연결됩니다.

내 컴퓨터에서 개발할 때 쓰려면 구글은 redirect URI에 `http://localhost:5173/oauth/callback/google`을 하나 더 넣고, GitHub는 앱을 하나 더 만들어 `http://localhost:5173/oauth/callback/github`을 넣습니다. 키는 `.env`에 넣습니다.

## 새 버전 올리기

main에 머지하고 Actions가 성공한 뒤(이미지가 만들어진 뒤)에 합니다.

```bash
cd ~/TerseLog/deploy
./backup.sh
git pull
nano .env.prod          # TERSELOG_TAG를 새 sha- 값으로 바꾼다. 이전 값은 적어 둔다
dc pull app
dc up -d --wait
dc ps
```

앱이 다시 켜지는 동안 들어온 요청은 잠시 기다렸다가 처리됩니다. 화면(프론트)은 main에 머지하면 저절로 배포됩니다. 서버와 화면이 함께 바뀌었으면 서버를 먼저 올리세요.

## 이전 버전으로 되돌리기

`.env.prod`의 `TERSELOG_TAG`를 이전 값으로 바꾸고 실행합니다.

```bash
dc up -d --wait
```

DB 구조는 되돌아가지 않습니다. 새 버전이 DB의 칸이나 표를 **지우거나 이름을 바꿨다면** 옛 버전이 켜지지 않습니다. 그때는 올리기 직전 백업으로 `./restore.sh`를 실행하세요(자세한 조건은 `docs/environment.md` "롤백").

## 문제가 생기면

먼저 상태와 기록을 봅니다.

```bash
cd ~/TerseLog/deploy
dc ps
dc logs --tail 50 app
dc logs --tail 50 caddy
```

| 보이는 것 | 확인할 것 |
|---|---|
| `required variable … is missing a value` | `.env.prod`에서 그 이름의 칸이 비어 있습니다 |
| `manifest unknown` 또는 이미지를 못 받음 | `TERSELOG_TAG` 오타, 또는 Actions가 아직 안 끝남 |
| `app`이 계속 재시작됨 | `dc logs app`의 마지막 오류. 설정이 틀리면 어떤 이름이 문제인지 나옵니다 |
| 관리자 설정 때문에 안 켜짐 | `ADMIN_*` 세 칸을 모두 채우거나 모두 비웠는지, 6단계의 글자 규칙에 맞는지 |
| 밖에서 접속이 안 됨(시간 초과) | 3단계 포트 규칙, `api` 기록의 IP. 그래도 안 되면 `sudo systemctl restart docker` |
| https 인증서 오류 | `api`가 회색 구름인지, `dc logs caddy`에 나온 이유 |
| 화면은 열리는데 글 목록이 안 나옴 | 브라우저 주소가 `https://terselog.com`인지(`…workers.dev` 주소에서는 원래 안 됩니다) |
| 가입 메일이 안 옴 | 스팸함, Resend의 도메인이 Verified인지와 **Emails**의 발송 기록, `SPRING_MAIL_PASSWORD` |
| 구글·GitHub 버튼이 안 보임 | `.env.prod`의 ID와 SECRET을 둘 다 넣었는지, `dc up -d --wait`를 다시 했는지 |
| 구글에서 `redirect_uri_mismatch`, GitHub에서 redirect_uri 오류 | 등록한 콜백 주소가 위의 주소와 글자까지 같은지(끝의 `/`도 안 됩니다) |
| 다녀오면 "지금은 이 방법으로 로그인할 수 없습니다" | `dc logs app`에 `error=invalid_client`가 있으면 SECRET을 잘못 넣은 것입니다 |
| TerseWatch의 `check`에서 로그 파일이 `FAIL` | `/var/log/terselog`의 주인이 10001인지(`ls -ldn /var/log/terselog`). 고친 뒤 `dc restart app` |
| 디스크가 가득 참 | `df -h /`, `du -sh ~/terselog-backups`, `docker image prune` |

화면에 나온 오류 번호(traceId)가 있으면 `dc logs app | grep <번호>`로 그 요청의 기록을 바로 찾을 수 있습니다.

`dc down -v`는 **글과 회원을 모두 지웁니다.** 쓰지 마세요. 멈추기만 할 때는 `dc stop`입니다.

## 아직 확인하지 못한 것

아래는 실제 서버와 도메인이 있어야 확인할 수 있습니다. 배포하면서 확인되면 이 절에서 지웁니다.

- Oracle 서버(ARM)에서의 첫 실행과 포트 열기
- 진짜 https 인증서 발급, Resend의 실제 메일 발송
- 진짜 구글·GitHub 로그인(가짜 구글·GitHub로만 확인했습니다)
- 방문자의 실제 IP가 서버까지 전달되는지
- TerseWatch의 systemd 설치와 진짜 텔레그램 알림(같은 설정으로 가짜 텔레그램에 보내는 것까지만 확인했습니다)
