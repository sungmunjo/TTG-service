// TTG-service 배포 파이프라인
// main 에 push → GitHub webhook → 이미지 빌드 → ECR push → 서비스 서버에서 docker compose 로 교체
//
// Jenkins 쪽 준비물 (자세한 순서는 PR 설명/가이드 참고)
//  - Jenkins 서버에 docker, aws cli 설치 + ECR push 권한이 있는 IAM Role 연결
//  - 플러그인: Pipeline, Git, GitHub, SSH Agent
//  - Credentials: app-server-ssh (서비스 서버 접속용 SSH 키, 사용자 ubuntu)
//  - Manage Jenkins > System > Global properties 의 환경변수: AWS_REGION, ECR_REGISTRY, APP_HOST
pipeline {
    agent any

    triggers {
        githubPush()
    }

    options {
        disableConcurrentBuilds()
        buildDiscarder(logRotator(numToKeepStr: '20'))
    }

    environment {
        IMAGE = "${env.ECR_REGISTRY}/ttg-service"
        DEPLOY_DIR = '/opt/ttg'
    }

    stages {
        stage('Build image') {
            steps {
                script {
                    env.TAG = sh(script: 'git rev-parse --short HEAD', returnStdout: true).trim()
                }
                sh 'docker build -t $IMAGE:$TAG -t $IMAGE:latest talkTogether'
            }
        }

        stage('Push to ECR') {
            steps {
                sh '''
                    aws ecr get-login-password --region $AWS_REGION \
                      | docker login --username AWS --password-stdin $ECR_REGISTRY
                    docker push $IMAGE:$TAG
                    docker push $IMAGE:latest
                '''
            }
        }

        stage('Deploy') {
            steps {
                sshagent(credentials: ['app-server-ssh']) {
                    sh '''
                        SSH="ssh -o StrictHostKeyChecking=accept-new ubuntu@$APP_HOST"
                        # compose/nginx 설정도 저장소에서 관리하므로 매번 같이 올린다 (.env 는 서버에만 있음)
                        # default.conf 만 바뀌면 compose 가 nginx 를 다시 만들지 않으므로, 문법 검사 후 reload 로 반영한다
                        scp -o StrictHostKeyChecking=accept-new -r deploy/docker-compose.yml deploy/nginx ubuntu@$APP_HOST:$DEPLOY_DIR/
                        $SSH "cd $DEPLOY_DIR \
                          && sed -i 's/^API_TAG=.*/API_TAG=$TAG/' .env \
                          && aws ecr get-login-password --region $AWS_REGION | docker login --username AWS --password-stdin $ECR_REGISTRY \
                          && docker compose pull api \
                          && docker compose up -d --remove-orphans \
                          && docker compose exec -T nginx nginx -t \
                          && docker compose exec -T nginx nginx -s reload \
                          && docker image prune -f"
                    '''
                }
            }
        }
    }

    post {
        always {
            sh 'docker image prune -f || true'
        }
    }
}
