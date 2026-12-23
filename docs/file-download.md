# Spring Boot에서 파일 다운로드 구현하기

Discodeit 프로젝트에서 업로드된 파일(프로필 이미지, 메시지 첨부파일)을 클라이언트가 내려받을 수 있도록 다운로드 API를 만들었다. 이 글에서는 요청이 들어와서 파일이 브라우저에 저장되기까지의 흐름을 정리한다. 특히 다음 두 가지를 자세히 다룬다.

- 파일 정보를 다루는 **Repository**와 파일 내용을 다루는 **Storage**를 왜 나눴는가
- 응답을 만들 때 넣은 **HTTP 헤더**(`Content-Type`, `Content-Disposition`, `Content-Length`)가 각각 무슨 일을 하는가

## 목차

1. [전체 흐름 한눈에 보기](#1-전체-흐름-한눈에-보기)
2. [단계별로 따라가기](#2-단계별로-따라가기)
   - [2-1. 컨트롤러: 요청 받기](#2-1-컨트롤러-요청-받기)
   - [2-2. 서비스: DB에서 메타데이터 찾기](#2-2-서비스-db에서-메타데이터-찾기)
   - [2-3. 스토리지: 디스크에서 파일 열기](#2-3-스토리지-디스크에서-파일-열기)
   - [2-4. 스토리지: HTTP 응답 조립하기](#2-4-스토리지-http-응답-조립하기)
3. [Repository와 Storage를 나눈 이유](#3-repository와-storage를-나눈-이유)
   - [3-1. 처음에는 DB에 파일을 통째로 넣었다](#3-1-처음에는-db에-파일을-통째로-넣었다)
   - [3-2. 무엇이 문제였나](#3-2-무엇이-문제였나)
   - [3-3. 메타데이터와 바이너리로 역할 나누기](#3-3-메타데이터와-바이너리로-역할-나누기)
   - [3-4. 인터페이스로 저장소를 바꿀 수 있게 하기](#3-4-인터페이스로-저장소를-바꿀-수-있게-하기)
   - [3-5. 나누면서 새로 생긴 고민](#3-5-나누면서-새로-생긴-고민)
4. [응답 헤더 자세히 보기](#4-응답-헤더-자세히-보기)
   - [4-1. Content-Type: 이 데이터는 무엇인가](#4-1-content-type-이-데이터는-무엇인가)
   - [4-2. Content-Disposition: 보여줄까, 저장할까](#4-2-content-disposition-보여줄까-저장할까)
   - [4-3. Content-Length: 얼마나 큰가](#4-3-content-length-얼마나-큰가)
   - [4-4. 실제 응답 예시](#4-4-실제-응답-예시)
5. [본문을 스트림으로 보내는 이유](#5-본문을-스트림으로-보내는-이유)
6. [파일이 없을 때: 404는 어디서 나오나](#6-파일이-없을-때-404는-어디서-나오나)
7. [정리](#7-정리)

---

## 1. 전체 흐름 한눈에 보기

클라이언트는 다음 주소로 요청을 한 번 보내면 된다.

```
GET /api/binaryContents/{binaryContentId}/download
```

서버 안에서는 이 요청이 네 단계를 거친다.

```
클라이언트
   │  GET /api/binaryContents/{id}/download
   ▼
BinaryContentController      ① id를 받아 서비스와 스토리지에 일을 맡긴다
   │
   ├──▶ BinaryContentService   ② DB에서 파일 정보(이름, 타입, 크기)를 찾는다
   │        └──▶ BinaryContentRepository ──▶ DB
   │
   └──▶ BinaryContentStorage   ③ 디스크에서 실제 파일을 연다
            │                  ④ 헤더와 본문을 붙여 응답을 만든다
            └──▶ 로컬 디스크 (.discodeit/storage/{id})
```

핵심은 **파일 정보는 DB에서, 파일 내용은 디스크에서** 따로 가져온다는 점이다. 둘을 이어 주는 것은 파일의 `id`다.

## 2. 단계별로 따라가기

### 2-1. 컨트롤러: 요청 받기

```java
@GetMapping("/{binaryContentId}/download")
public ResponseEntity<?> download(@PathVariable("binaryContentId") UUID contentId) {
    BinaryContent binaryContent = binaryContentService.find(contentId);
    return binaryContentStorage.download(binaryContentMapper.toDto(binaryContent));
}
```

컨트롤러는 직접 하는 일이 거의 없다. 경로에서 `id`를 꺼낸 뒤 이렇게 나눠 맡긴다.

- 파일 정보를 찾는 일은 **서비스**에 맡긴다.
- 실제 파일을 내보내는 일은 **스토리지**에 맡긴다.

스토리지에는 엔티티를 그대로 넘기지 않고, 매퍼로 DTO로 바꿔서 넘긴다.

### 2-2. 서비스: DB에서 메타데이터 찾기

서비스는 Repository로 `id`에 해당하는 `BinaryContent`를 찾는다. 이 엔티티에는 파일 내용이 없고 다음 세 가지 정보만 있다.

| 필드 | 의미 | 쓰이는 곳 |
|---|---|---|
| `fileName` | 업로드할 때의 원래 파일 이름 | `Content-Disposition`의 파일명 |
| `contentType` | 파일 종류 (예: `image/png`) | `Content-Type` |
| `size` | 바이트 단위 크기 | `Content-Length` |

해당 `id`가 DB에 없으면 여기서 `NoSuchElementException`이 발생하고, 응답은 404가 된다.

### 2-3. 스토리지: 디스크에서 파일 열기

로컬 스토리지는 파일을 `저장 루트 폴더/{id}` 경로에 저장한다. 루트 폴더는 `application.yml`의 `discodeit.storage.local.root-path` 값으로 정한다.

파일명을 원래 이름이 아니라 `id`로 저장했기 때문에 얻는 장점이 있다.

- `id`만 알면 경로를 바로 계산할 수 있다.
- 사용자가 같은 이름의 파일을 여러 번 올려도 겹치지 않는다.
- 파일명에 `../` 같은 문자열을 넣어 다른 폴더에 접근하는 공격(경로 조작)을 걱정하지 않아도 된다.

디스크에 파일이 없으면 이 단계에서도 `NoSuchElementException`을 던진다. 파일이 있으면 파일을 **통째로 읽지 않고**, 읽을 수 있는 통로인 `InputStream`만 열어서 돌려준다.

### 2-4. 스토리지: HTTP 응답 조립하기

```java
InputStreamResource resource = new InputStreamResource(get(binaryContent.getId()));

ResponseEntity.BodyBuilder response = ResponseEntity.ok()
        .contentType(toMediaType(binaryContent.getContentType()))
        .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
                .filename(binaryContent.getFileName(), StandardCharsets.UTF_8)
                .build()
                .toString());
if (binaryContent.getSize() != null) {
    response.contentLength(binaryContent.getSize());
}
return response.body(resource);
```

2-3에서 연 스트림을 본문에 넣는다. 그리고 2-2에서 찾은 메타데이터로 헤더 세 개를 채운다. 각 헤더가 하는 일은 [4장](#4-응답-헤더-자세히-보기)에서 자세히 설명한다.

## 3. Repository와 Storage를 나눈 이유

### 3-1. 처음에는 DB에 파일을 통째로 넣었다

처음 구현에서는 `BinaryContent` 엔티티에 `byte[] bytes` 필드가 있었다. 파일 이름, 타입, 크기와 **파일 내용 전체**가 DB의 한 행에 함께 들어 있었다. 그래서 Repository 하나로 저장과 조회를 모두 처리할 수 있었다.

### 3-2. 무엇이 문제였나

구현은 간단했지만 파일이 커지고 많아질수록 문제가 드러난다.

- **메모리 부담**: 엔티티를 조회할 때마다 파일 내용 전체가 메모리에 올라온다. 메시지 목록에서 첨부파일 이름만 보여주고 싶어도 그렇다.
- **DB 부담**: 큰 바이너리가 쌓이면 DB 용량이 빠르게 늘고, 백업이나 복제도 느려진다. DB는 검색하고 관계를 맺는 데이터를 다루는 데 강하다. 이미지나 PDF 같은 큰 덩어리를 보관하는 일에는 디스크나 S3 같은 파일 저장소가 더 알맞다.
- **저장소를 바꾸기 어려움**: 나중에 파일을 S3로 옮기고 싶어져도 파일이 엔티티 안에 들어 있으면 엔티티와 스키마부터 고쳐야 한다.

### 3-3. 메타데이터와 바이너리로 역할 나누기

그래서 데이터를 성격에 따라 둘로 나눴다.

| | Repository | Storage |
|---|---|---|
| 다루는 것 | 메타데이터 (이름, 타입, 크기) | 바이너리 (실제 파일 내용) |
| 저장 위치 | DB (`binary_contents` 테이블) | 로컬 디스크 (`.discodeit/storage`) |
| 잘하는 일 | 검색, 다른 엔티티와 관계 맺기, 트랜잭션 | 큰 데이터를 싸게 보관하고 조금씩 읽기 |

두 저장소를 잇는 것은 `id` 하나뿐이다. 업로드할 때는 먼저 Repository에 메타데이터를 저장해 `id`를 받는다. 그다음 그 `id`를 파일 이름으로 써서 Storage에 내용을 저장한다. 다운로드는 이 순서를 그대로 거꾸로 따라간다.

이렇게 나누면 메시지 목록처럼 파일 정보만 필요한 곳에서는 디스크를 전혀 건드리지 않는다. 실제 파일 내용은 다운로드할 때만 읽는다.

### 3-4. 인터페이스로 저장소를 바꿀 수 있게 하기

Storage는 `BinaryContentStorage` 인터페이스로 정의하고, 지금은 `LocalBinaryContentStorage`가 이를 구현한다. 이 구현은 다음 조건이 있을 때만 Bean으로 등록된다.

```java
@ConditionalOnProperty(name = "discodeit.storage.type", havingValue = "local")
```

나중에 S3 구현을 추가할 때는 이렇게 하면 된다.

1. `discodeit.storage.type=s3`일 때 등록되는 구현 클래스를 하나 더 만든다.
2. 설정 값만 바꾼다.

컨트롤러와 서비스는 인터페이스에만 의존하기 때문에 코드를 고칠 필요가 없다.

### 3-5. 나누면서 새로 생긴 고민

저장소가 둘로 나뉘면서 **두 저장소의 상태가 어긋날 수 있다**는 고민이 생겼다.

- **디스크에는 있는데 DB에는 없는 경우**: 파일을 쓴 뒤 트랜잭션이 롤백된 경우다. 예를 들어 메시지에 첨부파일을 저장한 다음 이어지는 작업이 실패하는 상황이 있다. DB 트랜잭션은 디스크에 쓴 파일까지 되돌려 주지 않는다. 그래서 주인 없는 파일이 남는다.
- **DB에는 있는데 디스크에는 없는 경우**: 파일 쓰기 자체가 실패하면 예외가 발생하고 트랜잭션이 롤백되어 메타데이터도 함께 사라진다. 그래서 정상적인 흐름에서는 잘 생기지 않는다. 하지만 누군가 저장 폴더를 지우거나 서버를 옮기면서 파일이 빠지면 생길 수 있다. 다운로드할 때 파일이 있는지 확인하는 로직(2-3)이 이 상황을 404로 처리한다.

하나의 저장소를 쓸 때는 없던 문제다. 역할을 나눠서 얻는 이점과 함께 감수해야 하는 비용이라고 생각한다. 주기적으로 주인 없는 파일을 정리하는 작업은 다음 과제로 남겨 두었다.

## 4. 응답 헤더 자세히 보기

HTTP 응답은 **헤더**와 **본문**으로 이루어진다. 본문에는 파일 바이트만 들어간다. 브라우저는 그 바이트가 무엇인지, 어떻게 처리해야 하는지를 헤더를 보고 판단한다.

### 4-1. Content-Type: 이 데이터는 무엇인가

`Content-Type`은 본문이 어떤 종류의 데이터인지 알려 준다. 값은 `종류/세부종류` 형태의 **MIME 타입**이다.

| 값 | 의미 |
|---|---|
| `image/png` | PNG 이미지 |
| `application/pdf` | PDF 문서 |
| `text/plain` | 일반 텍스트 |
| `application/octet-stream` | 어떤 종류인지 모르는 바이너리 |

이 프로젝트에서는 업로드할 때 클라이언트가 보낸 타입을 그대로 저장한다. 그런데 이 값은 클라이언트가 정한 것이라 비어 있거나 형식이 잘못됐을 수 있다. 그래서 `toMediaType()`에서 값을 해석해 보고, 실패하면 `application/octet-stream`으로 대신한다. 이 값은 "무엇인지는 모르지만 바이트 덩어리"라는 뜻이라 가장 안전한 기본값이다.

Spring에서는 문자열로 헤더를 직접 넣는 대신 `contentType(MediaType)` 메서드를 쓸 수 있다. `MediaType`으로 해석하는 과정에서 형식 검사가 함께 이루어진다는 장점이 있다.

### 4-2. Content-Disposition: 보여줄까, 저장할까

같은 PNG 파일이라도 브라우저는 두 가지로 처리할 수 있다. 화면에 바로 보여줄 수도 있고, 파일로 저장할 수도 있다. 어느 쪽으로 할지 알려 주는 헤더가 `Content-Disposition`이다.

| 값 | 브라우저 동작 |
|---|---|
| `inline` | 가능하면 화면에 바로 보여 준다 (기본값) |
| `attachment` | 저장 대화상자를 띄우거나 바로 다운로드한다 |

다운로드 API이므로 `attachment`를 썼다. 이미지 미리보기 API를 따로 만든다면 이 값만 `inline`으로 바꾸면 된다.

`attachment`를 쓰면 보안상 이점도 있다. 사용자가 HTML 파일을 올리고 `Content-Type`을 `text/html`로 보냈다고 해 보자. `inline`이었다면 브라우저가 그 HTML을 우리 사이트 주소에서 실행한다. 그 안에 스크립트가 들어 있으면 XSS 공격이 될 수 있다. `attachment`로 내려보내면 파일로 저장될 뿐 실행되지 않는다.

**한글 파일명 문제**

`Content-Disposition`에는 저장할 파일 이름도 담는다. 문제는 HTTP 헤더가 원래 ASCII 문자만 안전하게 담을 수 있다는 점이다. `보고서 v1.pdf` 같은 이름을 그대로 넣으면 브라우저마다 다르게 깨진다.

그래서 `ContentDisposition.attachment().filename(이름, UTF_8)`처럼 문자셋을 함께 넘겼다. 그러면 Spring이 아래와 같은 헤더를 만들어 준다.

```
Content-Disposition: attachment;
    filename="=?UTF-8?Q?=EB=B3=B4=EA=B3=A0=EC=84=9C_v1.pdf?=";
    filename*=UTF-8''%EB%B3%B4%EA%B3%A0%EC%84%9C%20v1.pdf
```

> 실제로는 한 줄로 나간다. 읽기 쉽게 줄을 나눴다.

파일 이름이 두 가지 형식으로 들어간다.

- `filename*`: RFC 5987/6266에서 정한 표준 방식이다. 문자셋을 밝히고 UTF-8 바이트를 `%XX` 형태로 인코딩한다. 요즘 브라우저는 이 값을 우선 사용한다.
- `filename`: `filename*`를 이해하지 못하는 오래된 클라이언트를 위한 예비 값이다.

헤더 문자열을 직접 이어 붙이지 않고 `ContentDisposition` 빌더를 쓴 이유가 이것이다. 인코딩 규칙을 직접 구현하지 않아도 된다.

### 4-3. Content-Length: 얼마나 큰가

`Content-Length`는 본문이 몇 바이트인지 알려 준다. 이 값이 있으면 다음과 같은 이점이 있다.

- 브라우저가 다운로드 진행률(%)과 남은 시간을 보여 줄 수 있다.
- 받는 쪽이 본문이 어디서 끝나는지 정확히 안다.

DB에 저장된 `size`를 그대로 썼다. 값이 없을 때는 헤더를 생략한다. 이때는 서버가 데이터를 여러 조각으로 나눠 보내는 방식(chunked)으로 전송된다. 다운로드는 정상적으로 되지만 진행률은 표시되지 않는다.

### 4-4. 실제 응답 예시

`보고서 v1.pdf`(204,800바이트)를 내려받을 때의 응답은 대략 이렇게 생겼다.

```
HTTP/1.1 200 OK
Content-Type: application/pdf
Content-Disposition: attachment; filename="=?UTF-8?Q?=EB=B3=B4=EA=B3=A0=EC=84=9C_v1.pdf?="; filename*=UTF-8''%EB%B3%B4%EA%B3%A0%EC%84%9C%20v1.pdf
Content-Length: 204800

(PDF 바이트 …)
```

## 5. 본문을 스트림으로 보내는 이유

본문에는 `byte[]` 대신 `InputStreamResource`를 넣었다.

- `byte[]`를 쓰면 파일 전체를 메모리에 올린 뒤에야 보내기 시작한다. 500MB 파일을 동시에 열 명이 받으면 메모리 5GB가 필요하다.
- `InputStreamResource`를 쓰면 Spring이 응답을 쓰면서 스트림에서 조금씩 읽어 바로 보낸다. 파일 크기와 상관없이 한 번에 쓰는 메모리는 작은 버퍼 정도다.

다 보낸 뒤 스트림은 Spring이 닫아 준다. 그래서 컨트롤러나 스토리지에서 따로 `close()`를 호출하지 않아도 된다.

## 6. 파일이 없을 때: 404는 어디서 나오나

파일이 없는 경우는 두 가지가 있다. 두 경우 모두 같은 예외를 던지고, `GlobalExceptionHandler`가 이 예외를 404 응답으로 바꾼다.

| 상황 | 예외가 나는 곳 |
|---|---|
| DB에 해당 `id`가 없음 | `BasicBinaryContentService.find()` |
| DB에는 있지만 디스크에 파일이 없음 | `LocalBinaryContentStorage.get()` |

클라이언트 입장에서는 이유가 무엇이든 "그 파일은 없다"는 같은 결과다. 그래서 같은 상태 코드로 응답했다.

한 가지 한계도 있다. 스트림을 이미 보내기 시작한 뒤에 디스크 읽기가 실패하면, 응답 헤더(200)가 이미 나간 상태다. 이때는 에러 JSON으로 바꿔 보낼 수 없고 연결이 중간에 끊긴다.

## 7. 정리

- 다운로드는 **DB에서 메타데이터를 찾고 → 디스크에서 파일을 열고 → 헤더와 함께 스트림으로 보내는** 세 단계다.
- **Repository와 Storage를 나눈 이유**: 메타데이터는 DB가, 큰 바이너리는 파일 저장소가 더 잘 다룬다. 인터페이스로 분리해 두었기 때문에 설정만 바꿔서 저장소를 교체할 수 있다. 대신 두 저장소가 어긋날 수 있다는 점은 따로 관리해야 한다.
- **헤더의 역할**:
  - `Content-Type`은 데이터의 종류를 알려 준다.
  - `Content-Disposition`은 보여줄지 저장할지와 파일 이름을 알려 준다.
  - `Content-Length`는 크기를 알려 준다.
- 한글 파일명은 `ContentDisposition` 빌더에 UTF-8을 넘기면 표준 방식(`filename*`)으로 인코딩된다.
