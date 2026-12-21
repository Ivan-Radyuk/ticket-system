
pipeline {


    agent any


    triggers {
        pollSCM('H/2 * * * *')
    }


    parameters {
        choice(
            name: 'ENVIRONMENT',
            choices: ['dev', 'test'],
            description: 'Окружение для развёртывания, запуска и проверки приложения'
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
                        bat 'chcp 65001 >nul & mvn -B test -Dtest=!Reliability*Test'
                    }
                }
            }
            post {
                always {
                    junit 'target/surefire-reports/*.xml'
                }
            }
        }


        stage('Reliability Testing') {
            steps {
                echo 'Stage: Reliability Testing -> mvn -B test -Dtest=Reliability*Test'
                bat 'chcp 65001 >nul & mvn -B test -Dtest=Reliability*Test'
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


        stage('Deploy') {
            steps {
                script {
                    def deployDir = env.DEPLOY_DIR ?: "D:\\Labs_archive\\IPPRPO\\deploy"
                    def jar = 'target\\ticket-system-1.0.0-shaded.jar'
                    echo "Каталог развёртывания: ${deployDir}"

                    // 1. Проверка наличия артефакта сборки
                    if (!fileExists('target/ticket-system-1.0.0-shaded.jar')) {
                        error("Исполняемый JAR-файл не найден: ${jar}")
                    }
                    echo "Артефакт найден: ${jar}"

                    // 2. Проверка наличия конфигурационных файлов
                    ['config/dev.properties', 'config/test.properties'].each { cfg ->
                        if (!fileExists(cfg)) {
                            error("Файл конфигурации не найден: ${cfg}")
                        }
                    }
                    echo "Конфигурационные файлы найдены"

                    // 3. Подготовка структуры каталога развёртывания
                    bat "chcp 65001 >nul & if not exist \"${deployDir}\" mkdir \"${deployDir}\""
                    bat "chcp 65001 >nul & if not exist \"${deployDir}\\config\" mkdir \"${deployDir}\\config\""
                    bat "chcp 65001 >nul & if not exist \"${deployDir}\\backup\" mkdir \"${deployDir}\\backup\""

                    // 4. Сохранение предыдущей версии перед заменой
                    bat "chcp 65001 >nul & if exist \"${deployDir}\\application.jar\" copy /Y \"${deployDir}\\application.jar\" \"${deployDir}\\backup\\previous-application.jar\" >nul"
                    bat "chcp 65001 >nul & if exist \"${deployDir}\\backup\\previous-application.jar\" (echo PREVIOUS_VERSION_SAVED) else (echo NO_PREVIOUS_VERSION_YET)"

                    // 5. Размещение новой версии
                    bat "chcp 65001 >nul & copy /Y \"${jar}\" \"${deployDir}\\application.jar\" >nul"
                    echo "Новая версия скопирована в ${deployDir}\\application.jar"

                    // 6. Копирование конфигураций (отдельно от JAR)
                    bat "chcp 65001 >nul & copy /Y \"config\\dev.properties\" \"${deployDir}\\config\\dev.properties\" >nul"
                    bat "chcp 65001 >nul & copy /Y \"config\\test.properties\" \"${deployDir}\\config\\test.properties\" >nul"
                    echo "Конфигурации dev.properties и test.properties скопированы"

                    // 7. Контроль состояния каталога развёртывания
                    // Выводим только ASCII-строку с хешем: локализованные сообщения
                    // certutil/dir/copy на русской Windows приходят в cp866 и портят
                    // консоль Jenkins (кракозябры), поэтому их вывод подавляем.
                    bat "chcp 65001 >nul & powershell -NoProfile -Command \"(Get-FileHash -LiteralPath '${deployDir}\\application.jar' -Algorithm SHA256).Hash\""
                    echo "Содержимое ${deployDir}:"
                    bat "chcp 65001 >nul & dir /B \"${deployDir}\""
                }
            }
        }


        stage('Run and Verify') {
            steps {
                script {
                    def deployDir = env.DEPLOY_DIR ?: "D:\\Labs_archive\\IPPRPO\\deploy"
                    def environment = params.ENVIRONMENT
                    def log = "${deployDir}\\verify.log"
                    echo "Запуск развёрнутого приложения с конфигурацией ${environment}"
                    try {
                        withCredentials([string(credentialsId: 'ticket-api-token',
                                               variable: 'TICKET_API_TOKEN')]) {
                            bat "chcp 65001 >nul & cd /d \"${deployDir}\" && java -Dapp.config=config\\${environment}.properties -jar application.jar --verify > verify.log 2>&1"
                        }
                        bat "chcp 65001 >nul & findstr /C:\"VERIFY-RESULT: OK\" \"${log}\""
                        echo "=== Развёртывание и проверка успешны ==="
                    } catch (err) {
                        echo "=== Проверка не пройдена - выполняется откат на предыдущую версию ==="
                        bat "chcp 65001 >nul & type \"${log}\""
                        bat "chcp 65001 >nul & if exist \"${deployDir}\\backup\\previous-application.jar\" (copy /Y \"${deployDir}\\backup\\previous-application.jar\" \"${deployDir}\\application.jar\" >nul & echo ROLLBACK_OK) else (echo ROLLBACK_IMPOSSIBLE_NO_PREVIOUS_VERSION & exit /b 1)"
                        throw err
                    }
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
