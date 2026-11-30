
pipeline {


    agent any


    triggers {
        pollSCM('H/2 * * * *')
    }


    parameters {
        choice(
            name: 'ENVIRONMENT',
            choices: ['dev', 'test'],
            description: 'Окружение для проверки конфигурации и запуска приложения'
        )
    }


    options {
        timestamps()
        buildDiscarder(logRotator(numToKeepStr: '10'))
    }


    environment {
        JAVA_HOME  = 'C:\\Program Files\\Java\\jdk-17'
        MAVEN_HOME = 'C:\\Maven\\apache-maven-3.9.16'
        PATH = "C:\\Program Files\\Java\\jdk-17\\bin;C:\\Maven\\apache-maven-3.9.16\\bin;${env.PATH}"
        MAVEN_OPTS = '-Dfile.encoding=UTF-8'
    }

    stages {


        stage('Checkout') {
            steps {
                checkout scm
            }
        }


        stage('Build') {
            steps {
                bat 'chcp 65001 >nul & mvn -B -e clean compile'
            }
        }



        stage('Static Analysis') {
            steps {
                echo 'Stage: Static Analysis -> mvn -B checkstyle:check'
                bat 'chcp 65001 >nul & mvn -B checkstyle:check'
            }
            post {
                success {
                    archiveArtifacts artifacts: 'target/checkstyle-result.xml',
                                     fingerprint: true
                }
            }
        }


        stage('Test') {
            steps {
                script {
                    withCredentials([string(credentialsId: 'ticket-api-token',
                                           variable: 'TICKET_API_TOKEN')]) {
                        bat 'chcp 65001 >nul & mvn -B test'
                    }
                }
            }
            post {
                always {
                    junit 'target/surefire-reports/*.xml'
                }
            }
        }


        stage('Package') {
            steps {
                bat 'chcp 65001 >nul & mvn -B package -DskipTests'
            }
            post {
                success {
                    archiveArtifacts artifacts: 'target/*.jar',
                                     fingerprint: true
                }
            }
        }


        stage('Configuration Check') {
            steps {
                script {
                    def environment = params.ENVIRONMENT
                    if (!(environment in ['dev', 'test'])) {
                        error("Неподдерживаемое окружение '${environment}'. Допустимые значения: dev, test")
                    }
                    echo "=== Проверка конфигурации окружения ${environment} ==="
                    echo "Файл конфигурации: config\\${environment}.properties"
                    withCredentials([string(credentialsId: 'ticket-api-token',
                                           variable: 'TICKET_API_TOKEN')]) {
                        bat "chcp 65001 >nul & java -Dapp.config=config\\${environment}.properties -jar target\\ticket-system-1.0.0-shaded.jar --check-config"
                    }
                }
            }
        }


        stage('Run with configuration') {
            steps {
                script {
                    def environment = params.ENVIRONMENT
                    echo "=== Запуск приложения с конфигурацией ${environment} ==="
                    withCredentials([string(credentialsId: 'ticket-api-token',
                                           variable: 'TICKET_API_TOKEN')]) {
                        bat "chcp 65001 >nul & java -Dapp.config=config\\${environment}.properties -Dapp.metrics.port=0 -Dapp.run.seconds=20 -jar target\\ticket-system-1.0.0-shaded.jar"
                    }
                }
            }
        }


        stage('Metrics Smoke Test') {
            steps {
                script {
                    def environment = params.ENVIRONMENT
                    echo 'Stage: Metrics Smoke Test -> start application and scrape /metrics'
                    withCredentials([string(credentialsId: 'ticket-api-token',
                                           variable: 'TICKET_API_TOKEN')]) {
                        bat "chcp 65001 >nul & start \"ticket-system-metrics\" /B cmd /c \"java -Dapp.config=config\\${environment}.properties -Dapp.metrics.port=0 -Dapp.metrics.port.file=target\\app-metrics.url -Dapp.run.seconds=90 -jar target\\ticket-system-1.0.0-shaded.jar > target\\app-metrics.log 2>&1\""
                        bat 'ping -n 15 127.0.0.1 >nul'
                        bat 'for /f "tokens=1" %%u in (target\\app-metrics.url) do curl.exe -s %%u > target\\metrics-scrape.txt'
                    }
                    bat 'findstr /C:"application_operations_total" target\\metrics-scrape.txt'
                    bat 'findstr /C:"application_operations_success_total" target\\metrics-scrape.txt'
                    bat 'findstr /C:"application_operations_error_total" target\\metrics-scrape.txt'
                    bat 'findstr /C:"application_tickets_sold_total" target\\metrics-scrape.txt'
                }
            }
            post {
                success {
                    archiveArtifacts artifacts: 'target/metrics-scrape.txt',
                                     fingerprint: true
                }
            }
        }
    }


    post {
        always {
            echo "===== Pipeline finished: ${currentBuild.currentResult} ====="
        }
    }
}
